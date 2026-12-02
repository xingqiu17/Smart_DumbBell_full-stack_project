#include "wifi_board.h"
#include "audio_codecs/es8311_audio_codec.h"
#include "display/lcd_display.h"
#include "application.h"
#include "button.h"
#include "config.h"
#include "i2c_device.h"
#include "iot/thing_manager.h"
#include "assets/lang_config.h"

#include <esp_log.h>
#include <driver/i2c_master.h>
#include <wifi_station.h>
#include <esp_lcd_panel_io.h>
#include <esp_lcd_panel_ops.h>
#include <esp_lcd_gc9a01.h>
#include "esp_wifi.h"

#include "bmi2.h"
#include "bmi270.h"
#include "bmm150.h"
#include "freertos/timers.h" 

#include <cmath>            // std::abs
#include "db_connect.h"     // User
#include "remote_data_service.h"
#include <cstring>     // for memset/memcpy/memcmp
#include "esp_timer.h" // for esp_timer_get_time()



// 在 AtomS3rEchoBaseBoard 类的私有成员里加：
#include "rfid_mfrc522_i2c.h"

// 读取 block4（16B）到 out4[16]；随后读取 block5 -> bit 取反 -> 写回 block5。
// 成功返回 true；失败已清场（Halt+StopCrypto1）。
static bool classic_read4_and_flip5(MFRC522_I2C& rfid, uint8_t out4[16]) {
    // 1) 鉴权：先 KeyA=FF...FF，不行再 KeyB=FF...FF
    MFRC522_I2C::MifareKey key{};
    for (int i = 0; i < 6; ++i) key.keyByte[i] = 0xFF;

    const MFRC522_I2C::Uid& uid = rfid.uid();

    uint8_t st = rfid.PCD_Authenticate(MFRC522Const::PICC_CMD_MF_AUTH_KEY_A, 4, &key, &uid);
    if (st != MFRC522Const::STATUS_OK) {
        st = rfid.PCD_Authenticate(MFRC522Const::PICC_CMD_MF_AUTH_KEY_B, 4, &key, &uid);
        if (st != MFRC522Const::STATUS_OK) {
            rfid.PICC_HaltA(); rfid.PCD_StopCrypto1();
            return false;
        }
    }

    // 2) 读 block 4
    uint8_t len = 18;
    st = rfid.MIFARE_Read(4, out4, &len);
    if (st != MFRC522Const::STATUS_OK || len < 16) {
        rfid.PICC_HaltA(); rfid.PCD_StopCrypto1();
        return false;
    }

    // 3) 读 block 5
    uint8_t b5[18] = {0}; len = 18;
    st = rfid.MIFARE_Read(5, b5, &len);
    if (st != MFRC522Const::STATUS_OK || len < 16) {
        rfid.PICC_HaltA(); rfid.PCD_StopCrypto1();
        return false;
    }

    // 4) 块5按位取反并写回
    for (int i = 0; i < 16; ++i) b5[i] ^= 0xFF;
    st = rfid.MIFARE_Write(5, b5, 16);

    // 5) 结束通信
    rfid.PICC_HaltA();
    rfid.PCD_StopCrypto1();

    return (st == MFRC522Const::STATUS_OK);
}

// 直接把配重增量(kg, 两位小数)落库
static bool UpdateHwWeightByDelta(float delta_kg) {
    auto& rds = RemoteDataService::GetInstance();
    int uid = rds.GetCurrentUserId();
    ESP_LOGI("RFID","uid:%d",uid);
    if (uid <= 0) {
        ESP_LOGW("RFID", "[DB] no bound user, skip update");
        return false;
    }

    User u{};
    if (!rds.GetUserInfo(uid, u)) {
        ESP_LOGE("RFID", "[DB] GetUserInfo(%d) failed", uid);
        return false;
    }

    float new_hw = u.hwWeight + delta_kg;
    if (new_hw < 0.0f) new_hw = 0.0f;

    bool ok = rds.UpdateTrainData(uid, u.aim, new_hw);
    if (ok) {
        ESP_LOGI("RFID", "[DB] uid=%d hwWeight: %.2f -> %.2f (delta=%.2f)",
                 uid, u.hwWeight, new_hw, delta_kg);
    } else {
        ESP_LOGE("RFID", "[DB] UpdateTrainData failed for uid=%d", uid);
    }
    return ok;
}


#define TAG "AtomS3R+EchoBase"

#define PI4IOE_ADDR          0x43
#define PI4IOE_REG_CTRL      0x00
#define PI4IOE_REG_IO_PP     0x07
#define PI4IOE_REG_IO_DIR    0x03
#define PI4IOE_REG_IO_OUT    0x05
#define PI4IOE_REG_IO_PULLUP 0x0D

LV_FONT_DECLARE(font_puhui_16_4);
LV_FONT_DECLARE(font_awesome_16_4);

class Pi4ioe : public I2cDevice {
public:
    Pi4ioe(i2c_master_bus_handle_t i2c_bus, uint8_t addr) : I2cDevice(i2c_bus, addr) {
        WriteReg(PI4IOE_REG_IO_PP, 0x00); // Set to high-impedance
        WriteReg(PI4IOE_REG_IO_PULLUP, 0xFF); // Enable pull-up
        WriteReg(PI4IOE_REG_IO_DIR, 0x6E); // Set input=0, output=1
        WriteReg(PI4IOE_REG_IO_OUT, 0xFF); // Set outputs to 1
    }

    void SetSpeakerMute(bool mute) {
        WriteReg(PI4IOE_REG_IO_OUT, mute ? 0x00 : 0xFF);
    }
};

class Lp5562 : public I2cDevice {
public:
    Lp5562(i2c_master_bus_handle_t i2c_bus, uint8_t addr) : I2cDevice(i2c_bus, addr) {
        WriteReg(0x00, 0B01000000); // Set chip_en to 1
        WriteReg(0x08, 0B00000001); // Enable internal clock
        WriteReg(0x70, 0B00000000); // Configure all LED outputs to be controlled from I2C registers

        // PWM clock frequency 558 Hz
        auto data = ReadReg(0x08);
        data = data | 0B01000000;
        WriteReg(0x08, data);
    }

    void SetBrightness(uint8_t brightness) {
        // Map 0~100 to 0~255
        brightness = brightness * 255 / 100;
        WriteReg(0x0E, brightness);
    }
};

class CustomBacklight : public Backlight {
public:
    CustomBacklight(Lp5562* lp5562) : lp5562_(lp5562) {}

    void SetBrightnessImpl(uint8_t brightness) override {
        if (lp5562_) {
            lp5562_->SetBrightness(brightness);
        } else {
            ESP_LOGE(TAG, "LP5562 not available");
        }
    }

private:
    Lp5562* lp5562_ = nullptr;
};

static const gc9a01_lcd_init_cmd_t gc9107_lcd_init_cmds[] = {
    //  {cmd, { data }, data_size, delay_ms}
    {0xfe, (uint8_t[]){0x00}, 0, 0},
    {0xef, (uint8_t[]){0x00}, 0, 0},
    {0xb0, (uint8_t[]){0xc0}, 1, 0},
    {0xb2, (uint8_t[]){0x2f}, 1, 0},
    {0xb3, (uint8_t[]){0x03}, 1, 0},
    {0xb6, (uint8_t[]){0x19}, 1, 0},
    {0xb7, (uint8_t[]){0x01}, 1, 0},
    {0xac, (uint8_t[]){0xcb}, 1, 0},
    {0xab, (uint8_t[]){0x0e}, 1, 0},
    {0xb4, (uint8_t[]){0x04}, 1, 0},
    {0xa8, (uint8_t[]){0x19}, 1, 0},
    {0xb8, (uint8_t[]){0x08}, 1, 0},
    {0xe8, (uint8_t[]){0x24}, 1, 0},
    {0xe9, (uint8_t[]){0x48}, 1, 0},
    {0xea, (uint8_t[]){0x22}, 1, 0},
    {0xc6, (uint8_t[]){0x30}, 1, 0},
    {0xc7, (uint8_t[]){0x18}, 1, 0},
    {0xf0,
    (uint8_t[]){0x1f, 0x28, 0x04, 0x3e, 0x2a, 0x2e, 0x20, 0x00, 0x0c, 0x06,
                0x00, 0x1c, 0x1f, 0x0f},
    14, 0},
    {0xf1,
    (uint8_t[]){0x00, 0x2d, 0x2f, 0x3c, 0x6f, 0x1c, 0x0b, 0x00, 0x00, 0x00,
                0x07, 0x0d, 0x11, 0x0f},
    14, 0},
};

class AtomS3rEchoBaseBoard : public WifiBoard {
private:
    // MFRC522
    MFRC522_I2C* rfid_ = nullptr;   // ← 新增
    bool rfid_ready_ = false;      // ← 新增：读头是否已就绪
    bool scanning_ = false;
    TaskHandle_t scan_task_ = nullptr;

    //iic
    i2c_master_bus_handle_t i2c_bus_;
    i2c_master_bus_handle_t i2c_bus_internal_;
    Pi4ioe* pi4ioe_ = nullptr;
    Lp5562* lp5562_ = nullptr;
    Display* display_ = nullptr;
    esp_lcd_panel_handle_t panel_handle_ = nullptr;
    Button boot_button_;
    bool is_echo_base_connected_ = false;

    // === 扫描循环任务：每20ms轮询一次，有卡即处理 present 翻转、写回块4、累加总重 ===
    // 扫描任务：识别 MIFARE Classic，翻转 present 并据此 +/− 配重；仅通过 LOG 打印结果

    // static void ScanLoopTask(void* arg) {
    //     auto self = static_cast<AtomS3rEchoBaseBoard*>(arg);
    //     auto rfid = self->rfid_;
    //     ESP_LOGI("RFID", "[scan] started");

    //     // “本卡已处理”闸门 & 离场去抖
    //     bool armed = true;
    //     int  miss_cnt = 0;
    //     const int kMissThresh = 5;                    // 连续 5 次无 ATQA 才算离开
    //     const TickType_t kScanInterval = pdMS_TO_TICKS(50);

    //     while (self->scanning_) {
    //         vTaskDelay(kScanInterval);

    //         if (!armed) {
    //             // 已处理过，等待卡真正离开（REQA+WUPA 连续 miss）
    //             if (!rfid->PICC_IsNewCardPresent()) {
    //                 if (++miss_cnt >= kMissThresh) {
    //                     armed = true;
    //                     miss_cnt = 0;
    //                     ESP_LOGI("RFID", "card departed -> re-armed");
    //                 }
    //             } else {
    //                 miss_cnt = 0; // 仍在
    //             }
    //             continue;
    //         }

    //         // 只在“armed”状态才尝试一次完整选卡
    //         if (!rfid->PICC_IsNewCardPresent()) continue;
    //         if (!rfid->PICC_ReadCardSerial())   continue;

    //         const MFRC522_I2C::Uid& uid = rfid->uid();

    //         // 认证（KeyA -> KeyB）
    //         MFRC522_I2C::MifareKey key{};
    //         for (int i = 0; i < 6; ++i) key.keyByte[i] = 0xFF;

    //         uint8_t st = rfid->PCD_Authenticate(MFRC522Const::PICC_CMD_MF_AUTH_KEY_A, 4, &key, &uid);
    //         if (st != MFRC522Const::STATUS_OK) {
    //             st = rfid->PCD_Authenticate(MFRC522Const::PICC_CMD_MF_AUTH_KEY_B, 4, &key, &uid);
    //         }
    //         if (st != MFRC522Const::STATUS_OK) {
    //             rfid->PICC_HaltA();
    //             rfid->PCD_StopCrypto1();
    //             continue;
    //         }

    //         // 读块4/5
    //         uint8_t b4[18] = {0}, len4 = sizeof(b4);
    //         uint8_t b5[18] = {0}, len5 = sizeof(b5);
    //         uint8_t st4 = rfid->MIFARE_Read(4, b4, &len4);
    //         uint8_t st5 = rfid->MIFARE_Read(5, b5, &len5);
    //         if (st4 != MFRC522Const::STATUS_OK || st5 != MFRC522Const::STATUS_OK || len4 < 16 || len5 < 16) {
    //             rfid->PICC_HaltA();
    //             rfid->PCD_StopCrypto1();
    //             continue;
    //         }

    //         // 解析 + 业务
    //         uint32_t raw   = ((uint32_t)b4[0]<<24)|((uint32_t)b4[1]<<16)|((uint32_t)b4[2]<<8)|((uint32_t)b4[3]);
    //         int32_t  units = (int32_t)(raw >> 2);
    //         bool minus = (b5[0] & 0x01) != 0;
    //         // Application::GetInstance().AdjustWeight(minus ? -units : +units);
    //         {
    //             int show = uid.size < 4 ? uid.size : 4;
    //             ESP_LOGI("RFID", "UID[%u]=  blk4=(%02X %02X %02X %02X) raw=%lu units=%ld op=%s",
    //                     uid.size, b4[0], b4[1], b4[2], b4[3],
    //                     (unsigned long)raw, (long)units, minus ? "-" : "+");
    //             if (show > 0) {
    //                 char line[32]={0}; int off=0;
    //                 for (int i=0;i<show && off<(int)sizeof(line);++i)
    //                     off += snprintf(line+off, sizeof(line)-off, "%02X ", uid.uidByte[i]);
    //                 ESP_LOGI("RFID", "UID head: %s", line);
    //             }
    //         }

    //         // 翻转块5 bit0，失败重试一次
    //         uint8_t new5[16]; memcpy(new5, b5, 16); new5[0] ^= 0x01;
    //         uint8_t wst = rfid->MIFARE_Write(5, new5, 16);
    //         if (wst != MFRC522Const::STATUS_OK) {
    //             vTaskDelay(pdMS_TO_TICKS(4));
    //             wst = rfid->MIFARE_Write(5, new5, 16);
    //         }
    //         ESP_LOGI("RFID", "flip block5 bit0: %s (0x%02X)", (wst==MFRC522Const::STATUS_OK?"OK":"FAIL"), wst);

    //         // 结束会话
    //         rfid->PICC_HaltA();
    //         rfid->PCD_StopCrypto1();

    //         // 本卡已处理 → 只有真正离场（连续 miss）才允许下一次
    //         armed    = false;
    //         miss_cnt = 0;
    //     }

    //     self->scan_task_ = nullptr;
    //     ESP_LOGI("RFID", "[scan] stopped");
    //     vTaskDelete(nullptr);
    // }

    // 扫描任务：识别 MIFARE Classic，基于块4/5 计算加减配重，并与后端数据库同步
    static void ScanLoopTask(void* arg) {
        auto self = static_cast<AtomS3rEchoBaseBoard*>(arg);
        auto rfid = self->rfid_;
        ESP_LOGI("RFID", "[scan] started");

        // 同一卡只触发一次：卡离开后才“解锁”
        bool waiting_departure = false;
        uint8_t latched_uid[10] = {0};
        uint8_t latched_sz      = 0;
        int absence_streak      = 0;
        constexpr int kAbsenceConsecutive = 5;       // 调大一点更抗抖
        constexpr TickType_t kPollDelay   = pdMS_TO_TICKS(40);

        while (self->scanning_) {
            // 等待离开态：必须连续多次检测不到卡才重新武装
            if (waiting_departure) {
                if (!rfid->PICC_IsNewCardPresent()) {
                    if (++absence_streak >= kAbsenceConsecutive) {
                        waiting_departure = false;
                        absence_streak = 0;
                        latched_sz = 0;
                        memset(latched_uid, 0, sizeof(latched_uid));
                        ESP_LOGI("RFID", "card departed -> re-armed");
                    }
                } else {
                    absence_streak = 0;
                }
                vTaskDelay(kPollDelay);
                continue;
            }

            // 轮询新卡并成功选卡
            if (!rfid->PICC_IsNewCardPresent()) { vTaskDelay(kPollDelay); continue; }
            if (!rfid->PICC_ReadCardSerial())    { vTaskDelay(kPollDelay); continue; }

            const MFRC522_I2C::Uid& uid = rfid->uid();
            // 同一卡在未离开前不重复处理
            if (latched_sz == uid.size && latched_sz > 0 &&
                memcmp(latched_uid, uid.uidByte, latched_sz) == 0) {
                vTaskDelay(kPollDelay);
                continue;
            }

            // ======= 认证 + 读块4/5 =======
            MFRC522_I2C::MifareKey key{}; for (int i = 0; i < 6; ++i) key.keyByte[i] = 0xFF;

            uint8_t st = rfid->PCD_Authenticate(MFRC522Const::PICC_CMD_MF_AUTH_KEY_A, 4, &key, &uid);
            if (st != MFRC522Const::STATUS_OK)
                st = rfid->PCD_Authenticate(MFRC522Const::PICC_CMD_MF_AUTH_KEY_B, 4, &key, &uid);
            if (st != MFRC522Const::STATUS_OK) {
                rfid->PICC_HaltA(); rfid->PCD_StopCrypto1();
                vTaskDelay(pdMS_TO_TICKS(80));
                continue;
            }

            uint8_t b4[18] = {0}; uint8_t len4 = sizeof(b4);
            uint8_t b5[18] = {0}; uint8_t len5 = sizeof(b5);
            uint8_t st4 = rfid->MIFARE_Read(4, b4, &len4);
            uint8_t st5 = rfid->MIFARE_Read(5, b5, &len5);
            if (st4 != MFRC522Const::STATUS_OK || st5 != MFRC522Const::STATUS_OK || len4 < 16 || len5 < 16) {
                rfid->PICC_HaltA(); rfid->PCD_StopCrypto1();
                vTaskDelay(pdMS_TO_TICKS(80));
                continue;
            }

            // --- 从块4解析数值：4字节大端的“百倍整数”，两位小数 ---
            // 例：00 00 00 7D => 0x0000007D = 125 => 1.25 kg
            uint32_t raw =
                (uint32_t)b4[0] << 24 |
                (uint32_t)b4[1] << 16 |
                (uint32_t)b4[2] <<  8 |
                (uint32_t)b4[3];

            float val_kg = (float)raw / 100.0f;     // <<< 关键：两位小数
            bool minus  = (b5[0] & 0x01) != 0;      // 0=加，1=减
            float signed_delta = minus ? -val_kg : +val_kg;

            // 打印
            int show = uid.size < 4 ? uid.size : 4;
            ESP_LOGI("RFID",
                    "UID[%u]=  blk4=(%02X %02X %02X %02X) raw=%lu val=%.2f kg op=%s",
                    uid.size, b4[0], b4[1], b4[2], b4[3],
                    (unsigned long)raw, val_kg, minus ? "-" : "+");
            if (show > 0) {
                char line[64] = {0}; int off = 0;
                for (int i = 0; i < show; ++i) {
                    off += snprintf(line + off, sizeof(line) - off, "%02X ", uid.uidByte[i]);
                    if (off >= (int)sizeof(line)) break;
                }
                ESP_LOGI("RFID", "UID head: %s", line);
            }

            // ======= 翻转块5 bit0 写回（失败则重试一次：重新认证再写）=======
            auto write_block5_once = [&](const uint8_t src[16]) -> uint8_t {
                uint8_t tmp[16]; memcpy(tmp, src, 16); tmp[0] ^= 0x01;
                return rfid->MIFARE_Write(5, tmp, 16);
            };

            uint8_t wst = write_block5_once(b5);
            if (wst != MFRC522Const::STATUS_OK) {
                // 停密→短延时→重新认证→再写一次
                rfid->PCD_StopCrypto1();
                vTaskDelay(pdMS_TO_TICKS(15));
                uint8_t re = rfid->PCD_Authenticate(MFRC522Const::PICC_CMD_MF_AUTH_KEY_A, 4, &key, &uid);
                if (re != MFRC522Const::STATUS_OK)
                    re = rfid->PCD_Authenticate(MFRC522Const::PICC_CMD_MF_AUTH_KEY_B, 4, &key, &uid);
                if (re == MFRC522Const::STATUS_OK) {
                    wst = write_block5_once(b5);
                }
            }
            ESP_LOGI("RFID", "flip block5 bit0: %s (0x%02X)",
                    (wst == MFRC522Const::STATUS_OK ? "OK" : "FAIL"), wst);

            // 结束这次会话
            rfid->PICC_HaltA();
            rfid->PCD_StopCrypto1();

            // ======= DB：绑定用户ID获取 + 读改写 =======
            int cur_uid = RemoteDataService::GetInstance().GetCurrentUserId();
            if (cur_uid <= 0) {
                auto& kv = Application::GetInstance().GetPairingSettings();
                int nvs_uid = kv.GetInt("user_id", 0);
                if (nvs_uid > 0) {
                    RemoteDataService::GetInstance().SetCurrentUserId(nvs_uid);
                    cur_uid = nvs_uid;
                    ESP_LOGI("RFID", "[DB] bind from NVS user_id=%d", cur_uid);
                }
            }

            if (cur_uid > 0) {
                User user{};
                if (RemoteDataService::GetInstance().GetUserInfo(cur_uid, user)) {
                    float old_w = user.hwWeight >= 0.f ? user.hwWeight : 0.f;
                    float new_w = old_w + signed_delta;
                    int aim = user.aim;
                    if (new_w < 0.f) new_w = 0.f;
                    bool ok = RemoteDataService::GetInstance().UpdateTrainData(cur_uid, aim /*aim*/, new_w);
                    ESP_LOGI("RFID", "[DB] uid=%d hwWeight: %.2f -> %.2f (%s)",
                            cur_uid, old_w, new_w, ok ? "OK" : "FAIL");
                    if (ok) {
                        Application::GetInstance().SendMcpWeightDelta(signed_delta);
                    }
                } else {
                    ESP_LOGW("RFID", "[DB] get user %d failed, skip update", cur_uid);
                }
            } else {
                ESP_LOGW("RFID", "[DB] no bound user, skip update");
            }

            // 锁定当前卡，直到离开
            latched_sz = uid.size;
            memcpy(latched_uid, uid.uidByte, latched_sz);
            waiting_departure = true;
            absence_streak = 0;

            // 给场路一点恢复时间
            vTaskDelay(pdMS_TO_TICKS(120));
        }

        self->scan_task_ = nullptr;
        ESP_LOGI("RFID", "[scan] stopped");
        vTaskDelete(nullptr);
    }




    void InitializeI2c() {
        // Initialize I2C peripheral
        i2c_master_bus_config_t i2c_bus_cfg = {
            .i2c_port = I2C_NUM_1,
            .sda_io_num = AUDIO_CODEC_I2C_SDA_PIN,
            .scl_io_num = AUDIO_CODEC_I2C_SCL_PIN,
            .clk_source = I2C_CLK_SRC_DEFAULT,
            .glitch_ignore_cnt = 7,
            .intr_priority = 0,
            .trans_queue_depth = 0,
            .flags = {
                .enable_internal_pullup = 1,
            },
        };
        ESP_ERROR_CHECK(i2c_new_master_bus(&i2c_bus_cfg, &i2c_bus_));
        
        i2c_bus_cfg.i2c_port = I2C_NUM_0;
        i2c_bus_cfg.sda_io_num = GPIO_NUM_45;
        i2c_bus_cfg.scl_io_num = GPIO_NUM_0;
        ESP_ERROR_CHECK(i2c_new_master_bus(&i2c_bus_cfg, &i2c_bus_internal_));
    }

    void I2cDetect() {
        is_echo_base_connected_ = false;
        uint8_t echo_base_connected_flag = 0x00;
        uint8_t address;
        printf("     0  1  2  3  4  5  6  7  8  9  a  b  c  d  e  f\r\n");
        for (int i = 0; i < 128; i += 16) {
            printf("%02x: ", i);
            for (int j = 0; j < 16; j++) {
                fflush(stdout);
                address = i + j;
                esp_err_t ret = i2c_master_probe(i2c_bus_, address, pdMS_TO_TICKS(200));
                if (ret == ESP_OK) {
                    printf("%02x ", address);
                    if (address == 0x18) {
                        echo_base_connected_flag |= 0xF0;
                    } else if (address == 0x43) {
                        echo_base_connected_flag |= 0x0F;
                    }
                } else if (ret == ESP_ERR_TIMEOUT) {
                    printf("UU ");
                } else {
                    printf("-- ");
                }
            }
            printf("\r\n");
        }
        is_echo_base_connected_ = (echo_base_connected_flag == 0xFF);
    }



    //关机函数
/*-----------------------------------------------------------
 |  关机 (light-sleep) 前：彻底关外设，降到 0.8-1 mA
 *----------------------------------------------------------*/
void PrepareForLightSleep()
{
    /* 背光 & LED */
    GetBacklight()->SetBrightness(0);
    if (lp5562_) lp5562_->SetBrightness(0);

    /* LCD 进入休眠 */

    esp_lcd_panel_disp_on_off(panel_handle_, false);  // 关

    /* 音频 & 功放 */
    if (pi4ioe_) pi4ioe_->SetSpeakerMute(true);
    auto codec = GetAudioCodec();
    codec->EnableInput(false);
    codec->EnableOutput(false);

    /* Wi-Fi 关闭 */
    esp_wifi_stop();

    /* IMU 省电（BMI270 / BMM150）*/
    // auto bmi_ptr = Application::GetBmiDev();
    // auto bmm_ptr = Application::GetBmmDev();

    // bmi270_set_power_mode(bmi_ptr, BMI270_PM_SUSPEND);

    // /* BMM150 sleep */
    // bmm150_settings cfg = {};                   // 先定义变量
    // cfg.pwr_mode = BMM150_POWERMODE_SLEEP;
    // bmm150_set_op_mode(&cfg, bmm_ptr);

    /* 可选：GPIO Hold 住功放/背光 EN，进一步省几十 µA */
    // gpio_hold_en(GPIO_NUM_xx);
}

/*-----------------------------------------------------------
 |  醒来后立即软复位，所以这里只做最小恢复，防止闪屏
 *----------------------------------------------------------*/
void RecoverFromLightSleep()
{
    /* 仅恢复背光到最低可见值，防止黑屏等待 */
    GetBacklight()->SetBrightness(10);
    esp_lcd_panel_disp_on_off(panel_handle_, true);   // Recover 中打开
}


    void CheckEchoBaseConnection() {
        if (is_echo_base_connected_) {
            return;
        }
        
        // Pop error page
        InitializeLp5562();
        InitializeSpi();
        InitializeGc9107Display();
        InitializeRfid();
        InitializeButtons();
        GetBacklight()->SetBrightness(100);
        display_->SetStatus(Lang::Strings::ERROR);
        display_->SetEmotion("sad");
        display_->SetChatMessage("system", "Echo Base\nnot connected");
        
        while (1) {
            ESP_LOGE(TAG, "Atomic Echo Base is disconnected");
            vTaskDelay(pdMS_TO_TICKS(1000));

            // Rerun detection
            I2cDetect();
            if (is_echo_base_connected_) {
                vTaskDelay(pdMS_TO_TICKS(500));
                I2cDetect();
                if (is_echo_base_connected_) {
                    ESP_LOGI(TAG, "Atomic Echo Base is reconnected");
                    vTaskDelay(pdMS_TO_TICKS(200));
                    esp_restart();
                }
            }
        }
    }

    void InitializePi4ioe() {
        ESP_LOGI(TAG, "Init PI4IOE");
        pi4ioe_ = new Pi4ioe(i2c_bus_, PI4IOE_ADDR);
        pi4ioe_->SetSpeakerMute(false);
    }

    void InitializeLp5562() {
        ESP_LOGI(TAG, "Init LP5562");
        lp5562_ = new Lp5562(i2c_bus_internal_, 0x30);
    }

    void InitializeSpi() {
        ESP_LOGI(TAG, "Initialize SPI bus");
        spi_bus_config_t buscfg = {};
        buscfg.mosi_io_num = GPIO_NUM_21;
        buscfg.miso_io_num = GPIO_NUM_NC;
        buscfg.sclk_io_num = GPIO_NUM_15;
        buscfg.quadwp_io_num = GPIO_NUM_NC;
        buscfg.quadhd_io_num = GPIO_NUM_NC;
        buscfg.max_transfer_sz = DISPLAY_WIDTH * DISPLAY_HEIGHT * sizeof(uint16_t);
        ESP_ERROR_CHECK(spi_bus_initialize(SPI3_HOST, &buscfg, SPI_DMA_CH_AUTO));
    }

    void InitializeGc9107Display() {
        ESP_LOGI(TAG, "Init GC9107 display");

        ESP_LOGI(TAG, "Install panel IO");
        esp_lcd_panel_io_handle_t io_handle = NULL;
        esp_lcd_panel_io_spi_config_t io_config = {};
        io_config.cs_gpio_num = GPIO_NUM_14;
        io_config.dc_gpio_num = GPIO_NUM_42;
        io_config.spi_mode = 0;
        io_config.pclk_hz = 40 * 1000 * 1000;
        io_config.trans_queue_depth = 10;
        io_config.lcd_cmd_bits = 8;
        io_config.lcd_param_bits = 8;
        ESP_ERROR_CHECK(esp_lcd_new_panel_io_spi(SPI3_HOST, &io_config, &io_handle));
    
        ESP_LOGI(TAG, "Install GC9A01 panel driver");
        esp_lcd_panel_handle_t panel_handle = NULL;
        gc9a01_vendor_config_t gc9107_vendor_config = {
            .init_cmds = gc9107_lcd_init_cmds,
            .init_cmds_size = sizeof(gc9107_lcd_init_cmds) / sizeof(gc9a01_lcd_init_cmd_t),
        };
        esp_lcd_panel_dev_config_t panel_config = {};
        panel_config.reset_gpio_num = GPIO_NUM_48; // Set to -1 if not use
        panel_config.rgb_endian = LCD_RGB_ENDIAN_BGR;
        panel_config.bits_per_pixel = 16; // Implemented by LCD command `3Ah` (16/18)
        panel_config.vendor_config = &gc9107_vendor_config;

        ESP_ERROR_CHECK(esp_lcd_new_panel_gc9a01(io_handle, &panel_config, &panel_handle_));
        ESP_ERROR_CHECK(esp_lcd_panel_reset(panel_handle_));
        ESP_ERROR_CHECK(esp_lcd_panel_init(panel_handle_));
        ESP_ERROR_CHECK(esp_lcd_panel_disp_on_off(panel_handle_, true));

        display_ = new SpiLcdDisplay(io_handle, panel_handle_,
                                    DISPLAY_WIDTH, DISPLAY_HEIGHT, DISPLAY_OFFSET_X, DISPLAY_OFFSET_Y, DISPLAY_MIRROR_X, DISPLAY_MIRROR_Y, DISPLAY_SWAP_XY,
                                    {
                                        .text_font = &font_puhui_16_4,
                                        .icon_font = &font_awesome_16_4,
                                        .emoji_font = font_emoji_32_init(),
                                    });
    }

    // void InitializeRfid() {
    //     // 把 RFID 挂到“外部 I²C”（就是 i2c_bus_）
    //     rfid_ = new MFRC522_I2C(i2c_bus_, 0x28 /*常见I2C地址*/);
    //     if (rfid_->PCD_Init() == ESP_OK) {
    //         ESP_LOGI("RFID", "MFRC522 ready on external I2C");
    //     } else {
    //         ESP_LOGW("RFID", "MFRC522 init failed");
    //     }
    // }

    void InitializeRfid() {
        // 外部 I2C 总线
        rfid_ = new MFRC522_I2C(i2c_bus_, 0x28 /*常见I2C地址*/);

        if (rfid_->PCD_Init() == ESP_OK) {
                // 一次性：和 Arduino 初始化后的做法一致，避免 7-bit 残留/碰撞位干扰
                rfid_->Force8BitIdleAndClear();
                rfid_->AntennaOn();
                rfid_ready_ = true;
                ESP_LOGI("RFID", "MFRC522 ready on external I2C");
        } 
        else {
                rfid_ready_ = false;
                ESP_LOGW("RFID", "MFRC522 init failed");
        }
    }

     void InitializeButtons() {
    // ① 冷启动延迟 300 ms 再启用按键功能（保留你的原设计）
    TimerHandle_t start_delay = xTimerCreate(
        "pwr_key_arm",
        pdMS_TO_TICKS(300),
        pdFALSE,
        this,
        [](TimerHandle_t xTimer)
        {
            auto self = static_cast<AtomS3rEchoBaseBoard*>(pvTimerGetTimerID(xTimer));

            // === 长按定时器：1200 ms 到时 → 强制进入休眠 ===
            static TimerHandle_t s_sleep_timer = nullptr;
            const TickType_t kLongPressTicks = pdMS_TO_TICKS(1200); // ← 阈值稍微拉长

            if (!s_sleep_timer) {
                s_sleep_timer = xTimerCreate(
                    "sleep_long_press", kLongPressTicks, pdFALSE, self,
                    [](TimerHandle_t) {
                        // 强打断：无条件触发 PowerOff（不做忙闲判断）
                        Application::GetInstance().SetDeviceState(kDeviceStatePowerOff);
                    });
            }

            // 按下：启动长按计时
            self->boot_button_.OnPressDown([]{
                if (s_sleep_timer) xTimerStart(s_sleep_timer, 0);
            });

            // 松手：取消长按（单击/短按自然空置）
            self->boot_button_.OnPressUp([]{
                if (s_sleep_timer) xTimerStop(s_sleep_timer, 0);
            });

            xTimerDelete(xTimer, 0);  // 用完一次性定时器
        });

    xTimerStart(start_delay, 0);

    // ② 双击：保留你原来的处理（Wi-Fi 重置 + 切换聊天）
    boot_button_.OnDoubleClick([this]{
        auto& app = Application::GetInstance();
        if (app.GetDeviceState() == kDeviceStateStarting &&
            !WifiStation::GetInstance().IsConnected()) {
            ResetWifiConfiguration();
        }
        app.ToggleChatState();
    });

    // Boot 键：扫卡 -> 认证 block4 -> 读/改/写 -> 更新远端配重
    // ③ 单击：RFID 扫描开/关
    // 单击：开/关 RFID 扫描
    boot_button_.OnClick([this]() {
        if (!rfid_ || !rfid_ready_) {
            ESP_LOGW("RFID", "Reader not ready yet");
            return;
        }

        if (!scanning_) {
            // —— 开始扫描 ——
            // 若上一次任务句柄还没清空，等它先退掉（最多等待 ~300ms）
            for (int i = 0; i < 10 && scan_task_ != nullptr; ++i) {
                vTaskDelay(pdMS_TO_TICKS(30));
            }

            scanning_ = true;
            if (scan_task_ == nullptr) {
                xTaskCreate(
                    [](void* p){ ScanLoopTask(p); },
                    "rfid_scan", 4096, this, 5, &scan_task_);
            }
            display_->SetStatus("RFID 扫描中…(单击停止)");
            ESP_LOGI("RFID", "scan toggled ON");
        } else {
            // —— 停止扫描 ——
            scanning_ = false;
            // 等待任务自清句柄（ScanLoopTask 末尾会置 nullptr）
            for (int i = 0; i < 20 && scan_task_ != nullptr; ++i) {
                vTaskDelay(pdMS_TO_TICKS(20));
            }
            display_->SetStatus("RFID 扫描已停止");
            ESP_LOGI("RFID", "scan toggled OFF");
        }
    });
    // boot_button_.OnClick([this]() {
    //     if (!rfid_) { ESP_LOGW("RFID", "Reader not ready"); return; }

    //     if (!scanning_) {
    //         // start
    //         scanning_ = true;
    //         if (scan_task_ == nullptr) {
    //             xTaskCreate([](void* p){ ScanLoopTask(p); },
    //                         "rfid_scan", 4096, this, 5, &scan_task_);
    //         }
    //         display_->SetStatus("RFID 扫描中…(单击停止)");
    //         ESP_LOGI("RFID", "scan toggled ON");
    //     } else {
    //         // stop —— 只改标志，句柄让任务退出前再清
    //         scanning_ = false;
    //         display_->SetStatus("RFID 扫描已停止");
    //         ESP_LOGI("RFID", "scan toggled OFF");
    //     }
    // });
}

    // 物联网初始化，添加对 AI 可见设备
    void InitializeIot() {
        auto& thing_manager = iot::ThingManager::GetInstance();
        thing_manager.AddThing(iot::CreateThing("Speaker"));
        thing_manager.AddThing(iot::CreateThing("Screen"));
    }

public:
    AtomS3rEchoBaseBoard() : boot_button_(BOOT_BUTTON_GPIO) {
        InitializeI2c();
        I2cDetect();
        CheckEchoBaseConnection();
        InitializePi4ioe();
        InitializeLp5562();
        InitializeSpi();
        InitializeGc9107Display();
        InitializeRfid();        
        InitializeButtons();
        InitializeIot();
        GetBacklight()->RestoreBrightness();
    }

    virtual AudioCodec* GetAudioCodec() override {
        static Es8311AudioCodec audio_codec(
            i2c_bus_, 
            I2C_NUM_1, 
            AUDIO_INPUT_SAMPLE_RATE, 
            AUDIO_OUTPUT_SAMPLE_RATE,
            AUDIO_I2S_GPIO_MCLK, 
            AUDIO_I2S_GPIO_BCLK, 
            AUDIO_I2S_GPIO_WS, 
            AUDIO_I2S_GPIO_DOUT, 
            AUDIO_I2S_GPIO_DIN,
            AUDIO_CODEC_GPIO_PA, 
            AUDIO_CODEC_ES8311_ADDR, 
            false);
        return &audio_codec;
    }

    virtual Display* GetDisplay() override {
        return display_;
    }

    virtual Backlight *GetBacklight() override {
        static CustomBacklight backlight(lp5562_);
        return &backlight;
    }
};

DECLARE_BOARD(AtomS3rEchoBaseBoard);
