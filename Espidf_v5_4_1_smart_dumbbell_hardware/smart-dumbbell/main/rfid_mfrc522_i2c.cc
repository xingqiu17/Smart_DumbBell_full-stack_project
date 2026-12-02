#include "rfid_mfrc522_i2c.h"
#include "esp_log.h"
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
using namespace MFRC522Const;

static const char* TAG = "MFRC522_I2C";

MFRC522_I2C::MFRC522_I2C(i2c_master_bus_handle_t bus, uint8_t i2c_addr) {
    i2c_device_config_t dev_cfg = {
        .dev_addr_length = I2C_ADDR_BIT_LEN_7,   // ✅ 7位地址
        .device_address  = i2c_addr,
        .scl_speed_hz    = 400000,
        .scl_wait_us     = 0,
        .flags = { .disable_ack_check = false },
    };
    ESP_ERROR_CHECK(i2c_master_bus_add_device(bus, &dev_cfg, &dev_));
}

// ===== 低层 I2C：全部改用 dev_ =====
esp_err_t MFRC522_I2C::writeReg(uint8_t reg, uint8_t value) {
    uint8_t buf[2] = {reg, value};
    return i2c_master_transmit(dev_, buf, 2, 50);
}
esp_err_t MFRC522_I2C::writeRegs(uint8_t reg, const uint8_t* data, size_t len) {
    uint8_t tmp[1+32];
    if (len > 32) return ESP_ERR_INVALID_SIZE;
    tmp[0] = reg;
    std::memcpy(tmp+1, data, len);                  // ✅ <cstring>
    return i2c_master_transmit(dev_, tmp, 1+len, 50);
}
esp_err_t MFRC522_I2C::readReg(uint8_t reg, uint8_t& value) {
    return i2c_master_transmit_receive(dev_, &reg, 1, &value, 1, 50);
}
esp_err_t MFRC522_I2C::readRegs(uint8_t reg, uint8_t* data, size_t len) {
    return i2c_master_transmit_receive(dev_, &reg, 1, data, len, 50);
}

void MFRC522_I2C::setBitMask(uint8_t reg, uint8_t mask) {
    uint8_t v=0; if (readReg(reg, v)==ESP_OK) writeReg(reg, v | mask);
}
void MFRC522_I2C::clearBitMask(uint8_t reg, uint8_t mask) {
    uint8_t v=0; if (readReg(reg, v)==ESP_OK) writeReg(reg, v & (~mask));
}

// esp_err_t MFRC522_I2C::PCD_Init() {
//     using namespace MFRC522Const;

//     esp_err_t er;

//     // 0) 软复位
//     er = writeReg(CommandReg, PCD_SoftReset);
//     if (er != ESP_OK) return er;
//     vTaskDelay(pdMS_TO_TICKS(50));                 // 给内部时钟/模拟前端稳定的时间

//     // 0.1) 确保 Crypto1 关闭（有些残留会导致后续 MIFARE 命令异常）
//     uint8_t s2 = 0;
//     (void)readReg(Status2Reg, s2);
//     if (s2 & 0x08) {
//         (void)writeReg(Status2Reg, static_cast<uint8_t>(s2 & ~0x08)); // 清 MFCrypto1On
//     }

//     // 1) 定时器参数（常用推荐值）
//     //    TModeReg:  TAuto=1        (bit7=1)
//     //    TPrescaler=0xA9, TReload=0x03E8 => 约 25ms 超时（SPI/I2C时序下实践稳定）
//     er = writeReg(TModeReg,       0x80); if (er != ESP_OK) return er;
//     er = writeReg(TPrescalerReg,  0xA9); if (er != ESP_OK) return er;
//     er = writeReg(TReloadRegH,    0x03); if (er != ESP_OK) return er;
//     er = writeReg(TReloadRegL,    0xE8); if (er != ESP_OK) return er;

//     // 2) 100% ASK + CRC 初值 0x6363（ISO14443A）
//     er = writeReg(TxASKReg, 0x40); if (er != ESP_OK) return er;
//     er = writeReg(ModeReg,  0x3D); if (er != ESP_OK) return er;

//     // 3) 统一回到 8-bit 帧 + 清 FIFO + 清碰撞位置
//     er = writeReg(BitFramingReg, 0x00); if (er != ESP_OK) return er; // 强制 8-bit 帧
//     er = writeReg(FIFOLevelReg,  0x80); if (er != ESP_OK) return er; // 清 FIFO
//     er = writeReg(CollReg,       0x80); if (er != ESP_OK) return er; // 清碰撞位

//     // 3.1) 清中断标志，免得后面误判
//     (void)writeReg(ComIrqReg, 0x7F);
//     (void)writeReg(DivIrqReg, 0x7F);

//     // 4) 拉满接收增益到 48 dB（RFCfgReg[6:4] = 111b）
//     uint8_t rfg = 0;
//     (void)readReg(RFCfgReg, rfg);
//     if ((rfg & 0x70) != 0x70) {
//         er = writeReg(RFCfgReg, static_cast<uint8_t>((rfg & ~0x70) | 0x70));
//         if (er != ESP_OK) return er;
//         (void)readReg(RFCfgReg, rfg);
//     }

//     // 5) 开天线：TxControlReg bit1:0 = 11
//     uint8_t txc = 0;
//     (void)readReg(TxControlReg, txc);
//     if ((txc & 0x03) != 0x03) {
//         er = writeReg(TxControlReg, static_cast<uint8_t>(txc | 0x03));
//         if (er != ESP_OK) return er;
//         esp_rom_delay_us(300); // 让PA网络稳定一下
//         (void)readReg(TxControlReg, txc);
//     }

//     // 6) 打印版本与关键寄存器，便于现场诊断
//     uint8_t ver = 0; (void)readReg(VersionReg, ver);
//     ESP_LOGI("RFID", "PCD_Init: Ver=0x%02X TxCtrl=0x%02X RFCfg=0x%02X", ver, txc, rfg);

//     return ESP_OK;
// }

esp_err_t MFRC522_I2C::PCD_Init() {
    using namespace MFRC522Const;

    // 0) 软复位
    writeReg(CommandReg, PCD_SoftReset);
    vTaskDelay(pdMS_TO_TICKS(50)); // 给内部时钟/模拟前端稳定

    // 0.1) 确保 Crypto1 关闭
    uint8_t s2 = 0;
    readReg(Status2Reg, s2);
    if (s2 & 0x08) writeReg(Status2Reg, static_cast<uint8_t>(s2 & ~0x08));

    // 1) 定时器参数（常用推荐值，约 25ms）
    writeReg(TModeReg,       0x80);
    writeReg(TPrescalerReg,  0xA9);
    writeReg(TReloadRegH,    0x03);
    writeReg(TReloadRegL,    0xE8);

    // 2) 100% ASK + CRC 初值 0x6363（ISO14443A）
    writeReg(TxASKReg, 0x40);
    writeReg(ModeReg,  0x3D);

    // 3) 统一回到 8-bit 帧 + 清 FIFO + 清碰撞位置 + 清 IRQ
    writeReg(BitFramingReg, 0x00);
    writeReg(FIFOLevelReg,  0x80);
    writeReg(CollReg,       0x80);
    writeReg(ComIrqReg,     0x7F);
    writeReg(DivIrqReg,     0x7F);

    // 4) 拉满接收增益到 48 dB（RFCfgReg[6:4] = 111b）
    uint8_t rfg = 0;
    readReg(RFCfgReg, rfg);
    if ((rfg & 0x70) != 0x70) {
        writeReg(RFCfgReg, static_cast<uint8_t>((rfg & ~0x70) | 0x70));
        readReg(RFCfgReg, rfg);
    }

    // 5) 开天线：TxControlReg bit1:0 = 11
    uint8_t txc = 0;
    readReg(TxControlReg, txc);
    if ((txc & 0x03) != 0x03) {
        writeReg(TxControlReg, static_cast<uint8_t>(txc | 0x03));
        esp_rom_delay_us(300); // 让PA网络稳定一下
        readReg(TxControlReg, txc);
    }

    // 6) 打印版本与关键寄存器
    uint8_t ver = 0; readReg(VersionReg, ver);
    ESP_LOGI("RFID", "PCD_Init: Ver=0x%02X TxCtrl=0x%02X RFCfg=0x%02X", ver, txc, rfg);
    return ESP_OK;
}


uint8_t MFRC522_I2C::calculateCRC(const uint8_t* data, uint8_t len, uint8_t* out2) {
    // 写入 FIFO, 触发 CalcCRC
    writeReg(CommandReg, PCD_Idle);
    writeReg(DivIrqReg, 0x04);             // 清 CRC 完成位
    writeReg(FIFOLevelReg, 0x80);          // 清 FIFO
    writeRegs(FIFODataReg, data, len);
    writeReg(CommandReg, PCD_CalcCRC);
    // 等待 CRC 完成
    for (int i=0; i<100; ++i) {
        uint8_t n=0; readReg(DivIrqReg, n);
        if (n & 0x04) break;
        vTaskDelay(1);
    }
    readReg(CRCResultRegL, out2[0]);
    readReg(CRCResultRegH, out2[1]);
    return STATUS_OK;
}

// uint8_t MFRC522_I2C::transceive(const uint8_t* sendData, uint8_t sendLen,
//                                 uint8_t* backData, uint8_t* backLen,
//                                 uint8_t* validBits) {
//     using namespace MFRC522Const;

//     // 先停到 Idle，清中断标志，再清 FIFO（与 Arduino 对齐）
//     writeReg(CommandReg, PCD_Idle);
//     writeReg(ComIrqReg, 0x7F);       // 清所有 IRQ 标志
//     writeReg(FIFOLevelReg, 0x80);    // 清 FIFO

//     // 写入待发数据
//     writeRegs(FIFODataReg, sendData, sendLen);

//     // 发起 Transceive，置 StartSend
//     writeReg(CommandReg, PCD_Transceive);
//     setBitMask(BitFramingReg, 0x80); // StartSend=1

//     // 轮询等待 RxIRq|IdleIrq，或 TimerIrq 超时
//     for (int i = 0; i < 1000; ++i) { // 最多 ~1000ms（每次 1ms）
//         uint8_t irq = 0;
//         readReg(ComIrqReg, irq);
//         if (irq & 0x30) break;           // RxIRq | IdleIrq
//         if (irq & 0x01) {                // TimerIrq
//             clearBitMask(BitFramingReg, 0x80); // **一定要清 StartSend**
//             writeReg(CommandReg, PCD_Idle);
//             return STATUS_TIMEOUT;
//         }
//         vTaskDelay(pdMS_TO_TICKS(1));
//     }

//     // **务必**清 StartSend，并回到 Idle，避免下一帧“连发”
//     clearBitMask(BitFramingReg, 0x80);
//     writeReg(CommandReg, PCD_Idle);

//     // 检查错误
//     uint8_t err = 0; readReg(ErrorReg, err);
//     if (err & 0x08) return STATUS_COLLISION;          // CollErr
//     if (err & 0x13) return STATUS_ERROR;              // BufferOvfl|ParityErr|ProtocolErr

//     // 读取 FIFO 返回
//     uint8_t n = 0; readReg(FIFOLevelReg, n);
//     if (n > *backLen) n = *backLen;
//     if (n) readRegs(FIFODataReg, backData, n);
//     *backLen = n;

//     if (validBits) {
//         uint8_t v = 0; readReg(ControlReg, v);
//         *validBits = v & 0x07;                        // 最后字节有效位数
//     }
//     return STATUS_OK;
// }

uint8_t MFRC522_I2C::transceive(const uint8_t* sendData, uint8_t sendLen,
                                uint8_t* backData, uint8_t* backLen,
                                uint8_t* validBits) {
    using namespace MFRC522Const;

    // 先停到 Idle，清中断标志，再清 FIFO（与 Arduino 对齐）
    writeReg(CommandReg, PCD_Idle);
    writeReg(ComIrqReg, 0x7F);       // 清所有 IRQ 标志
    writeReg(FIFOLevelReg, 0x80);    // 清 FIFO

    // 写入待发数据
    if (sendLen && sendData) {
        writeRegs(FIFODataReg, sendData, sendLen);
    }

    // 发起 Transceive，置 StartSend
    writeReg(CommandReg, PCD_Transceive);
    // 设置 StartSend=1（BitFramingReg bit7）
    uint8_t bf = 0; readReg(BitFramingReg, bf);
    writeReg(BitFramingReg, static_cast<uint8_t>(bf | 0x80));

    // 轮询等待 RxIRq|IdleIrq，或 TimerIrq 超时
    for (int i = 0; i < 1000; ++i) { // 最多 ~1000ms（每次 1ms）
        uint8_t irq = 0;
        readReg(ComIrqReg, irq);
        if (irq & 0x30) break;           // RxIRq | IdleIrq
        if (irq & 0x01) {                // TimerIrq
            // **一定要清 StartSend**，并回到 Idle，避免黏连
            uint8_t bf2 = 0; readReg(BitFramingReg, bf2);
            writeReg(BitFramingReg, static_cast<uint8_t>(bf2 & ~0x80));
            writeReg(CommandReg, PCD_Idle);
            return STATUS_TIMEOUT;
        }
        vTaskDelay(pdMS_TO_TICKS(1));
    }

    // **务必**清 StartSend，并回到 Idle，避免下一帧“连发”
    uint8_t bf3 = 0; readReg(BitFramingReg, bf3);
    writeReg(BitFramingReg, static_cast<uint8_t>(bf3 & ~0x80));
    writeReg(CommandReg, PCD_Idle);

    // 检查错误
    uint8_t err = 0; readReg(ErrorReg, err);
    if (err & 0x08) return STATUS_COLLISION;          // CollErr
    if (err & 0x13) return STATUS_ERROR;              // BufferOvfl|ParityErr|ProtocolErr

    // 读取 FIFO 返回
    uint8_t n = 0; readReg(FIFOLevelReg, n);
    if (backLen) {
        if (n > *backLen) n = *backLen;
        if (n && backData) readRegs(FIFODataReg, backData, n);
        *backLen = n;
    } else {
        // 上层不关心数据时也要把 FIFO 清理掉
        if (n) {
            uint8_t dump[64];
            uint8_t r = (n > sizeof(dump)) ? sizeof(dump) : n;
            readRegs(FIFODataReg, dump, r);
        }
    }

    if (validBits) {
        uint8_t v = 0; readReg(ControlReg, v);
        *validBits = v & 0x07;                        // 最后字节有效位数
    }
    return STATUS_OK;
}




// bool MFRC522_I2C::PICC_IsNewCardPresent() {
//     using namespace MFRC522Const;

//     uint8_t saved = 0; readReg(BitFramingReg, saved);

//     // 7-bit 帧发 REQA
//     writeReg(BitFramingReg, (uint8_t)((saved & ~0x07) | 0x07));
//     writeReg(CollReg, 0x80);

//     uint8_t cmd = PICC_CMD_REQA;
//     uint8_t atqa[4] = {0}; uint8_t alen = 2; uint8_t vbits = 7;
//     uint8_t st = transceive(&cmd, 1, atqa, &alen, &vbits);

//     // 恢复 8-bit
//     writeReg(BitFramingReg, (uint8_t)(saved & ~0x07));

//     if (st == STATUS_OK && alen == 2) return true;

//     // 尝试 WUPA（卡可能在 HALT）
//     writeReg(BitFramingReg, (uint8_t)((saved & ~0x07) | 0x07));
//     writeReg(CollReg, 0x80);
//     cmd = PICC_CMD_WUPA; alen = 2; vbits = 7;
//     st = transceive(&cmd, 1, atqa, &alen, &vbits);
//     writeReg(BitFramingReg, (uint8_t)(saved & ~0x07));

//     return (st == STATUS_OK && alen == 2);
// }

bool MFRC522_I2C::PICC_IsNewCardPresent() {
    using namespace MFRC522Const;

    // 备份 BitFraming，切 7-bit 帧给 REQA/WUPA
    uint8_t savedBF = 0;
    readReg(BitFramingReg, savedBF);
    uint8_t bf7 = (uint8_t)((savedBF & ~0x07) | 0x07);
    writeReg(BitFramingReg, bf7);

    // ValuesAfterColl=0，并清一次 CollReg（这两步和官方库一致）
    uint8_t coll = 0;
    readReg(CollReg, coll);
    coll &= (uint8_t)~0x80;
    writeReg(CollReg, coll);
    writeReg(CollReg, 0x80); // clear collision position

    // REQA
    uint8_t cmd = PICC_CMD_REQA;
    uint8_t atqa[4] = {0};
    uint8_t alen = 2;
    uint8_t vbits = 7;
    uint8_t st = transceive(&cmd, 1, atqa, &alen, &vbits);

    // 恢复成 8-bit 帧（后续 Anti-coll/Select 都用 8-bit）
    writeReg(BitFramingReg, (uint8_t)(savedBF & ~0x07));

    if (st == STATUS_OK && alen == 2) return true;

    // 尝试 WUPA（卡可能在 HALT）
    writeReg(BitFramingReg, bf7);
    readReg(CollReg, coll);
    coll &= (uint8_t)~0x80;
    writeReg(CollReg, coll);
    writeReg(CollReg, 0x80);

    cmd = PICC_CMD_WUPA;
    alen = 2; vbits = 7;
    st = transceive(&cmd, 1, atqa, &alen, &vbits);

    writeReg(BitFramingReg, (uint8_t)(savedBF & ~0x07));
    return (st == STATUS_OK && alen == 2);
}

// bool MFRC522_I2C::PICC_ReadCardSerial() {
//     using namespace MFRC522Const;

//     // 强制 8-bit 帧（避免 REQA/WUPA 残留 7-bit）
//     uint8_t saved = 0; readReg(BitFramingReg, saved);
//     uint8_t bf8   = (uint8_t)(saved & ~0x07);
//     writeReg(BitFramingReg, bf8);

//     // 清 FIFO & 碰撞保持位
//     writeReg(FIFOLevelReg, 0x80);
//     clearBitMask(CollReg, 0x80);          // ⚠️ 与 Arduino 库一致

//     // 汇总 UID
//     uint8_t aggUid[10] = {0};
//     uint8_t aggLen     = 0;
//     uint8_t lastSak    = 0;

//     auto anticoll_select = [&](uint8_t cascadeLevel, uint8_t& outSak) -> bool {
//         const uint8_t selCmd =
//             (cascadeLevel == 1) ? PICC_CMD_SEL_CL1 :
//             (cascadeLevel == 2) ? PICC_CMD_SEL_CL2 : PICC_CMD_SEL_CL3;

//         // ---- ANTICOLL: [SEL][0x20] （NVB=0x20）
//         // BitFramingReg: TxLastBits=0，RxAlign=0
//         writeReg(BitFramingReg, bf8);
//         clearBitMask(CollReg, 0x80);          // 清碰撞保持位

//         const uint8_t antic[2] = { selCmd, 0x20 };
//         uint8_t resp[10]  = {0};
//         uint8_t respLen   = sizeof(resp);
//         uint8_t validBits = 0;
//         uint8_t st = transceive(antic, sizeof(antic), resp, &respLen, &validBits);

//         if (st != STATUS_OK || respLen < 5) {
//             ESP_LOGW("RFID", "CL%u ANTICOLL fail st=0x%02X len=%u", cascadeLevel, st, respLen);
//             return false;
//         }

//         // ---- BCC 校验（CT=0x88 时，BCC = 0x88 ^ uid0 ^ uid1 ^ uid2）
//         const bool hasCT = (resp[0] == PICC_CMD_CT);
//         const uint8_t bcc = resp[4];
//         uint8_t xo = hasCT ?
//             (uint8_t)(0x88 ^ resp[1] ^ resp[2] ^ resp[3]) :
//             (uint8_t)(resp[0] ^ resp[1] ^ resp[2] ^ resp[3]);
//         if (xo != bcc) {
//             ESP_LOGW("RFID", "CL%u BCC mismatch (xo=%02X bcc=%02X)", cascadeLevel, xo, bcc);
//             return false;
//         }

//         // ---- 追加 UID 片段（CT 只追加后三字节；无 CT 追加四字节）
//         if (hasCT) {
//             if (aggLen + 3 > sizeof(aggUid)) return false;
//             std::memcpy(aggUid + aggLen, &resp[1], 3);
//             aggLen += 3;
//         } else {
//             if (aggLen + 4 > sizeof(aggUid)) return false;
//             std::memcpy(aggUid + aggLen, &resp[0], 4);
//             aggLen += 4;
//         }

//         // ---- SELECT: [SEL][0x70]+(5B: 可能含CT)+CRC_A
//         uint8_t sel[9] = { selCmd, 0x70, resp[0], resp[1], resp[2], resp[3], bcc, 0, 0 };
//         uint8_t crc2[2] = {0,0};
//         if (calculateCRC(sel, 7, crc2) != STATUS_OK) return false;
//         sel[7] = crc2[0]; sel[8] = crc2[1];

//         // 某些卡/克隆芯片偶发 IdleIrq 无返回，重试一次
//         auto do_select_once = [&](uint8_t* pSak, uint8_t* pLen) -> uint8_t {
//             uint8_t vbits = 0;
//             *pLen = 3; // 允许 SAK+可选CRC
//             return transceive(sel, sizeof(sel), pSak, pLen, &vbits);
//         };

//         uint8_t sakBuf[3] = {0};
//         uint8_t sakLen    = sizeof(sakBuf);
//         uint8_t st1 = do_select_once(sakBuf, &sakLen);
//         if (st1 != STATUS_OK || sakLen < 1) {
//             // 轻量重试一次
//             vTaskDelay(pdMS_TO_TICKS(1));
//             sakLen = sizeof(sakBuf);
//             uint8_t st2 = do_select_once(sakBuf, &sakLen);
//             if (st2 != STATUS_OK || sakLen < 1) {
//                 ESP_LOGW("RFID", "CL%u SELECT fail st1=0x%02X len1=%u st2=0x%02X len2=%u",
//                          cascadeLevel, st1, (unsigned)sakLen, st2, (unsigned)sakLen);
//                 return false;
//             }
//         }

//         outSak = sakBuf[0];
//         return true;
//     };

//     // ---- CL1
//     if (!anticoll_select(1, lastSak)) {
//         // 恢复 BitFramingReg
//         writeReg(BitFramingReg, saved);
//         return false;
//     }
//     // ---- CL2 / CL3（根据 SAK.bit2=1 判断是否还有级联）
//     if (lastSak & 0x04) {
//         if (!anticoll_select(2, lastSak)) { writeReg(BitFramingReg, saved); return false; }
//         if (lastSak & 0x04) {
//             // 极少见的 10 字节 UID
//             if (!anticoll_select(3, lastSak)) { writeReg(BitFramingReg, saved); return false; }
//         }
//     }

//     // ---- 汇总 UID 与 SAK
//     uid_.size = aggLen;
//     std::memcpy(uid_.uidByte, aggUid, aggLen);
//     uid_.sak  = lastSak;

//     // 恢复 BitFramingReg
//     writeReg(BitFramingReg, saved);
//     return true;
// }

// bool MFRC522_I2C::PICC_ReadCardSerial() {
//     using namespace MFRC522Const;

//     // 统一 8-bit 帧（REQA/WUPA 用完后要复原）
//     uint8_t bf = 0; readReg(BitFramingReg, bf);
//     bf &= (uint8_t)~0x07;
//     writeReg(BitFramingReg, bf);

//     // 清 FIFO / 碰撞位（与 Arduino 对齐）
//     writeReg(FIFOLevelReg, 0x80);
//     writeReg(CollReg, 0x80);

//     uint8_t aggUid[10] = {0};
//     uint8_t aggLen     = 0;
//     uint8_t lastSak    = 0;

//     auto anticoll_select = [&](uint8_t cl, uint8_t& outSak) -> bool {
//         const uint8_t sel =
//             (cl == 1) ? PICC_CMD_SEL_CL1 :
//             (cl == 2) ? PICC_CMD_SEL_CL2 : PICC_CMD_SEL_CL3;

//         // --- ANTICOLL: [SEL][0x20] → 期望返回 4B+BCC
//         const uint8_t antic[2] = { sel, 0x20 };
//         uint8_t resp[10] = {0}; uint8_t respLen = sizeof(resp);
//         uint8_t vbits = 0;
//         uint8_t st = transceive(antic, sizeof(antic), resp, &respLen, &vbits);
//         if (st != STATUS_OK || respLen < 5) {
//             ESP_LOGW("RFID", "CL%u ANTICOLL fail st=0x%02X len=%u", cl, st, respLen);
//             return false;
//         }

//         // BCC 校验（resp[0]==CT 则 XOR 0x88 与后三字节）
//         const bool hasCT = (resp[0] == PICC_CMD_CT);
//         const uint8_t bcc = resp[4];
//         uint8_t xo = hasCT ? (uint8_t)(0x88 ^ resp[1] ^ resp[2] ^ resp[3])
//                            : (uint8_t)(resp[0] ^ resp[1] ^ resp[2] ^ resp[3]);
//         if (xo != bcc) {
//             ESP_LOGW("RFID", "CL%u BCC mismatch", cl);
//             return false;
//         }

//         // 聚合 UID 片段
//         if (hasCT) {
//             if (aggLen + 3 > sizeof(aggUid)) return false;
//             std::memcpy(aggUid + aggLen, &resp[1], 3);
//             aggLen += 3;
//         } else {
//             if (aggLen + 4 > sizeof(aggUid)) return false;
//             std::memcpy(aggUid + aggLen, &resp[0], 4);
//             aggLen += 4;
//         }

//         // --- SELECT: [SEL][0x70]+(5B: 可能含CT)+CRC_A → 期望 SAK 1B
//         uint8_t selFrame[9] = { sel, 0x70, resp[0], resp[1], resp[2], resp[3], bcc, 0, 0 };
//         uint8_t crc[2] = {0,0};
//         if (calculateCRC(selFrame, 7, crc) != STATUS_OK) return false;
//         selFrame[7] = crc[0]; selFrame[8] = crc[1];

//         uint8_t sakBuf[3] = {0}; uint8_t sakLen = sizeof(sakBuf);
//         st = transceive(selFrame, sizeof(selFrame), sakBuf, &sakLen, &vbits);
//         if (st != STATUS_OK || sakLen < 1) {
//             ESP_LOGW("RFID", "CL%u SELECT fail st=0x%02X len=%u", cl, st, sakLen);
//             return false;
//         }
//         outSak = sakBuf[0];
//         return true;
//     };

//     // CL1
//     if (!anticoll_select(1, lastSak)) {
//         // 软复位读卡芯片，给下一轮一个干净起点
//         writeReg(CommandReg, PCD_SoftReset);
//         vTaskDelay(pdMS_TO_TICKS(5));
//         return false;
//     }
//     // 如果 SAK.bit2=1，说明还有下一级联
//     if (lastSak & 0x04) {
//         if (!anticoll_select(2, lastSak)) return false;
//         if (lastSak & 0x04) {
//             if (!anticoll_select(3, lastSak)) return false; // 极少见的 10 字节 UID
//         }
//     }

//     // 填充到成员 uid_
//     uid_.size = aggLen;
//     std::memcpy(uid_.uidByte, aggUid, aggLen);
//     uid_.sak = lastSak;

//     // 注意：这里**不 HALT**，留给上层（你在扫描任务里）读写完再 HALT。
//     return true;
// }

bool MFRC522_I2C::PICC_ReadCardSerial() {
    using namespace MFRC522Const;

    // 强制 8-bit
    uint8_t bf = 0;
    readReg(BitFramingReg, bf);
    bf &= (uint8_t)~0x07;
    writeReg(BitFramingReg, bf);

    // 清 FIFO & 清碰撞
    writeReg(FIFOLevelReg, 0x80);
    uint8_t coll = 0;
    readReg(CollReg, coll);
    coll &= (uint8_t)~0x80;
    writeReg(CollReg, coll);
    writeReg(CollReg, 0x80);

    // 关 CRC（TxMode/RxMode 的 CRCEn=bit7）
    uint8_t txm=0, rxm=0;
    readReg(TxModeReg, txm); readReg(RxModeReg, rxm);
    txm &= (uint8_t)~0x80; rxm &= (uint8_t)~0x80;
    writeReg(TxModeReg, txm); writeReg(RxModeReg, rxm);

    uint8_t aggUid[10] = {0}; uint8_t aggLen = 0; uint8_t lastSak = 0;

    auto anticoll_select = [&](uint8_t cl, uint8_t& outSak) -> bool {
        const uint8_t SEL =
            (cl == 1) ? PICC_CMD_SEL_CL1 :
            (cl == 2) ? PICC_CMD_SEL_CL2 : PICC_CMD_SEL_CL3;

        // ANTICOLL: [SEL][0x20]
        const uint8_t antic[2] = { SEL, 0x20 };
        uint8_t resp[10] = {0};
        uint8_t rlen = sizeof(resp);
        uint8_t vbits = 0;
        uint8_t st = transceive(antic, sizeof(antic), resp, &rlen, &vbits);
        // 期望 >=5B (NUID4 + BCC) 或 (CT+UID3+BCC)
        if (st != STATUS_OK || rlen < 5 || (rlen==1 && vbits!=0)) {
            ESP_LOGW("RFID", "CL%u ANTICOLL fail st=0x%02X len=%u vbits=%u", cl, st, rlen, vbits);
            return false;
        }

        const bool hasCT = (resp[0] == PICC_CMD_CT);
        const uint8_t bcc = resp[4];
        uint8_t xo = hasCT ? (uint8_t)(0x88 ^ resp[1] ^ resp[2] ^ resp[3])
                           : (uint8_t)(resp[0] ^ resp[1] ^ resp[2] ^ resp[3]);
        if (xo != bcc) {
            ESP_LOGW("RFID", "CL%u BCC mismatch", cl);
            return false;
        }

        // 追加 UID 片段
        if (hasCT) {
            if (aggLen + 3 > sizeof(aggUid)) return false;
            memcpy(aggUid + aggLen, &resp[1], 3);
            aggLen += 3;
        } else {
            if (aggLen + 4 > sizeof(aggUid)) return false;
            memcpy(aggUid + aggLen, &resp[0], 4);
            aggLen += 4;
        }

        // SELECT: [SEL][0x70] + (5B) + CRC_A
        uint8_t sel[9] = { SEL, 0x70, resp[0], resp[1], resp[2], resp[3], bcc, 0, 0 };
        uint8_t crc[2] = {0,0};
        if (calculateCRC(sel, 7, crc) != STATUS_OK) return false;
        sel[7] = crc[0]; sel[8] = crc[1];

        // （仍保持 CRC 关闭，因为我们已经手工附上 CRC_A）
        uint8_t sakBuf[3] = {0}; uint8_t sakLen = sizeof(sakBuf);
        uint8_t st2 = transceive(sel, sizeof(sel), sakBuf, &sakLen, &vbits);
        if (st2 != STATUS_OK || sakLen < 1) {
            ESP_LOGW("RFID", "CL%u SELECT fail st=0x%02X len=%u", cl, st2, sakLen);
            return false;
        }
        outSak = sakBuf[0];
        return true;
    };

    // CL1/CL2/CL3
    if (!anticoll_select(1, lastSak)) { PICC_HaltA(); PCD_StopCrypto1(); return false; }
    if (lastSak & 0x04) {
        if (!anticoll_select(2, lastSak)) { PICC_HaltA(); PCD_StopCrypto1(); return false; }
        if (lastSak & 0x04) {
            if (!anticoll_select(3, lastSak)) { PICC_HaltA(); PCD_StopCrypto1(); return false; }
        }
    }

    // 汇总
    uid_.size = aggLen;
    memcpy(uid_.uidByte, aggUid, aggLen);
    uid_.sak = lastSak;

    // 不在这里 HALT；让上层在完成认证/读写后 HALT
    return true;
}


uint8_t MFRC522_I2C::PCD_Authenticate(uint8_t keyType, uint8_t blockAddr,
                                      MifareKey* key, const Uid* uid) {
    uint8_t bf = 0; readReg(BitFramingReg, bf);
    if (bf & 0x07) writeReg(BitFramingReg, (uint8_t)(bf & 0xF8));
    // Command: [AuthCmd][Block][Key(6)][UID(4)]
    uint8_t buf[12];
    buf[0] = keyType;
    buf[1] = blockAddr;
    std::memcpy(&buf[2], key->keyByte, 6);
        // ⚠ 认证帧必须使用 UID 的“末4字节”（兼容 4B/7B UID）
    const uint8_t* uid4 = (uid->size >= 4) ? (&uid->uidByte[uid->size - 4]) : uid->uidByte;
    std::memcpy(&buf[8], uid4, 4);

    // 装入 FIFO，发 MFAuthent 命令
    writeReg(CommandReg, PCD_Idle);
    writeReg(FIFOLevelReg, 0x80);
    writeRegs(FIFODataReg, buf, sizeof(buf));
    writeReg(CommandReg, PCD_MFAuthent);

    // 等待 Status2Reg 的 MFCrypto1On 置位
    for (int i=0; i<25; ++i) {
        uint8_t s2=0; readReg(Status2Reg, s2);
        if (s2 & 0x08) return STATUS_OK;
        vTaskDelay(1);
    }
    return STATUS_ERROR;
}

uint8_t MFRC522_I2C::MIFARE_Read(uint8_t blockAddr, uint8_t* buffer, uint8_t* bufferSize) {
    // 确保 8-bit 对齐（防止上一次 REQA 留下 7-bit 设置）
    uint8_t bf = 0; readReg(BitFramingReg, bf);
    if (bf & 0x07) { bf &= 0xF8; writeReg(BitFramingReg, bf); }

    // 组帧：0x30 + addr + CRC_A
    uint8_t cmd[4] = { 0x30, blockAddr, 0, 0 };
    calculateCRC(cmd, 2, &cmd[2]);

    uint8_t back[18];
    uint8_t blen = sizeof(back);
    uint8_t vb   = 0;
    if (transceive(cmd, 4, back, &blen, &vb) != STATUS_OK) {
        return STATUS_ERROR;
    }

    // 允许 16 或 18 字节（16 数据 + 2 CRC）
    if (blen < 16) return STATUS_ERROR;
    if (*bufferSize < 16) return STATUS_ERROR;

    std::memcpy(buffer, back, 16);
    *bufferSize = 16;

    // （可选）有 18B 时做 CRC 校验，仅打印告警
    if (blen >= 18) {
        uint8_t crc[2];
        calculateCRC(back, 16, crc);
        if (back[16] != crc[0] || back[17] != crc[1]) {
            ESP_LOGW(TAG, "READ CRC mismatch: got %02X %02X expect %02X %02X",
                     back[16], back[17], crc[0], crc[1]);
        }
    }
    return STATUS_OK;
}



uint8_t MFRC522_I2C::MIFARE_Write(uint8_t blockAddr, const uint8_t* buffer, uint8_t bufferSize) {
    using namespace MFRC522Const;

    if (bufferSize != 16) {
        return STATUS_INVALID;
    }

    // Step 1: 发送写块命令 [A0][block] + CRC_A
    uint8_t cmd1[4] = { PICC_CMD_MF_WRITE, blockAddr, 0, 0 };
    calculateCRC(cmd1, 2, &cmd1[2]);

    uint8_t ack[3] = {0};
    uint8_t ackLen = sizeof(ack);
    uint8_t validBits = 0;

    if (transceive(cmd1, 4, ack, &ackLen, &validBits) != STATUS_OK) {
        return STATUS_ERROR;
    }
    // 按 MIFARE 规范，期望 4-bit ACK = 0x0A
    if (!(ackLen == 1 && (ack[0] & 0x0F) == 0x0A)) {
        return STATUS_ERROR;
    }

    // Step 2: 发送 16 字节数据 + CRC_A
    uint8_t frame[18];
    std::memcpy(frame, buffer, 16);
    calculateCRC(frame, 16, &frame[16]);

    ackLen = sizeof(ack);
    validBits = 0;
    if (transceive(frame, 18, ack, &ackLen, &validBits) != STATUS_OK) {
        return STATUS_ERROR;
    }
    if (!(ackLen == 1 && (ack[0] & 0x0F) == 0x0A)) {
        return STATUS_ERROR;
    }
    return STATUS_OK;
}

uint8_t MFRC522_I2C::MIFARE_UL_WritePage(uint8_t pageAddr, const uint8_t* fourBytes) {
    using namespace MFRC522Const;

    // 帧：[A2][page][d0][d1][d2][d3][CRC_A_L][CRC_A_H]
    uint8_t frame[8] = { PICC_CMD_UL_WRITE, pageAddr, fourBytes[0], fourBytes[1], fourBytes[2], fourBytes[3], 0, 0 };
    calculateCRC(frame, 6, &frame[6]);

    uint8_t ack[3] = {0};
    uint8_t ackLen = sizeof(ack);
    uint8_t validBits = 0;

    if (transceive(frame, sizeof(frame), ack, &ackLen, &validBits) != STATUS_OK) {
        return STATUS_ERROR;
    }
    // 期望 4-bit ACK = 0x0A
    if (!(ackLen == 1 && (ack[0] & 0x0F) == 0x0A)) {
        return STATUS_ERROR;
    }
    return STATUS_OK;
}


void MFRC522_I2C::PICC_HaltA() {
    uint8_t cmd[4] = {0x50, 0x00, 0, 0}; // HALT
    calculateCRC(cmd, 2, &cmd[2]);
    uint8_t dummy[4]; uint8_t dl=sizeof(dummy);
    transceive(cmd, 4, dummy, &dl);
}

void MFRC522_I2C::PCD_StopCrypto1() {
    clearBitMask(Status2Reg, 0x08);
}

// rfid_mfrc522_i2c.cc
uint8_t MFRC522_I2C::UL_Read16(uint8_t startPage, uint8_t out16[16]) {
    // 确保 8-bit 对齐（REQA/WUPA 才需要 7-bit）
    uint8_t bf = 0; readReg(MFRC522Const::BitFramingReg, bf);
    if (bf & 0x07) writeReg(MFRC522Const::BitFramingReg, (uint8_t)(bf & 0xF8));

    uint8_t cmd[4] = { 0x30, startPage, 0, 0 }; // READ 4 pages
    uint8_t crc[2] = {0,0};
    uint8_t st = calculateCRC(cmd, 2, crc);
    if (st != MFRC522Const::STATUS_OK) return st;
    cmd[2] = crc[0]; cmd[3] = crc[1];

    uint8_t back[24] = {0};
    uint8_t backLen = sizeof(back);
    uint8_t validBits = 0;
    st = transceive(cmd, sizeof(cmd), back, &backLen, &validBits);
    if (st != MFRC522Const::STATUS_OK) return st;
    if (backLen < 16) return MFRC522Const::STATUS_ERROR;

    memcpy(out16, back, 16);
    return MFRC522Const::STATUS_OK;
}


// rfid_mfrc522_i2c.cc
uint8_t MFRC522_I2C::UL_WritePageRaw(uint8_t page, const uint8_t data[4]) {
    // 确保 8-bit 对齐
    uint8_t bf = 0; readReg(MFRC522Const::BitFramingReg, bf);
    if (bf & 0x07) writeReg(MFRC522Const::BitFramingReg, (uint8_t)(bf & 0xF8));

    uint8_t cmd[8] = { 0xA2, page, data[0], data[1], data[2], data[3], 0, 0 };
    uint8_t crc[2] = {0,0};
    uint8_t st = calculateCRC(cmd, 6, crc);
    if (st != MFRC522Const::STATUS_OK) return st;
    cmd[6] = crc[0]; cmd[7] = crc[1];

    uint8_t back[8] = {0};
    uint8_t backLen = sizeof(back);
    uint8_t validBits = 0;
    st = transceive(cmd, sizeof(cmd), back, &backLen, &validBits);
    return st; // 宽松接受 ACK（部分卡返回 4-bit 0x0A）
}

esp_err_t MFRC522_I2C::AntennaOn() {
    uint8_t txc = 0;
    (void)readReg(TxControlReg, txc);
    if ((txc & 0x03) != 0x03) {
        esp_err_t er = writeReg(TxControlReg, static_cast<uint8_t>(txc | 0x03));
        if (er != ESP_OK) return er;
        esp_rom_delay_us(300);  // 让PA网络稳定
    }
    return ESP_OK;
}

esp_err_t MFRC522_I2C::AntennaOff() {
    uint8_t txc = 0;
    (void)readReg(TxControlReg, txc);
    return writeReg(TxControlReg, static_cast<uint8_t>(txc & ~0x03));
}

esp_err_t MFRC522_I2C::Force8BitIdleAndClear() {
    // 1) 回到 8-bit 帧
    esp_err_t er = writeReg(BitFramingReg, 0x00);
    if (er != ESP_OK) return er;

    // 2) 清 FIFO
    er = writeReg(FIFOLevelReg, 0x80);
    if (er != ESP_OK) return er;

    // 3) 清碰撞
    er = writeReg(CollReg, 0x80);
    if (er != ESP_OK) return er;

    // 4) 清中断位
    (void)writeReg(ComIrqReg, 0x7F);
    (void)writeReg(DivIrqReg, 0x7F);

    return ESP_OK;
}

