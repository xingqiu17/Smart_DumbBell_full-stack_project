#pragma once
#include <stdint.h>
#include <stddef.h>
#include "driver/i2c_master.h"
#include "esp_err.h"
#include <cstring>

// 仅实现项目所需最小子集
class MFRC522_I2C {
public:
    struct Uid {
        uint8_t size = 0;
        uint8_t uidByte[10]{};
        uint8_t sak = 0;
    };
    struct MifareKey { uint8_t keyByte[6]; };

    MFRC522_I2C(i2c_master_bus_handle_t bus, uint8_t i2c_addr = 0x28);
    esp_err_t PCD_Init();                                   // 复位 + 开天线
    bool      PICC_IsNewCardPresent();                      // REQA
    bool      PICC_ReadCardSerial();                        // ANTICOLL CL1
    uint8_t   PCD_Authenticate(uint8_t keyType, uint8_t blockAddr,
                               MifareKey* key, const Uid* uid);   // KeyA/KeyB 认证（只读 uid）
    uint8_t   MIFARE_Read(uint8_t blockAddr, uint8_t* buffer, uint8_t* bufferSize);

    void      PICC_HaltA();
    void      PCD_StopCrypto1();

    const Uid& uid() const { return uid_; }
    // 写 1 个 16B 数据块（MIFARE Classic 兼容写两步法）
    uint8_t MIFARE_Write(uint8_t blockAddr, const uint8_t* buffer, uint8_t bufferSize);
    uint8_t MIFARE_UL_WritePage(uint8_t pageAddr, const uint8_t* fourBytes);

    // class MFRC522_I2C { public: ... 里新增
    uint8_t UL_Read16(uint8_t startPage, uint8_t out16[16]);         // 0x30 读4页(16B)
    uint8_t UL_WritePageRaw(uint8_t page, const uint8_t data[4]);    // 0xA2 写1页(4B)

    // 添加：公开的天线与快速清场接口
    esp_err_t AntennaOn();      // 打开 TX1/TX2
    esp_err_t AntennaOff();     // 关闭 TX1/TX2
    esp_err_t Force8BitIdleAndClear(); // 回到 8-bit 帧，清 FIFO/碰撞/中断



private:

    // 低层
    esp_err_t writeReg(uint8_t reg, uint8_t value);
    esp_err_t writeRegs(uint8_t reg, const uint8_t* data, size_t len);
    esp_err_t readReg(uint8_t reg, uint8_t& value);
    esp_err_t readRegs(uint8_t reg, uint8_t* data, size_t len);

    // 工具
    void      setBitMask(uint8_t reg, uint8_t mask);
    void      clearBitMask(uint8_t reg, uint8_t mask);
    uint8_t   calculateCRC(const uint8_t* data, uint8_t len, uint8_t* out2);

    uint8_t   transceive(const uint8_t* sendData, uint8_t sendLen,
                         uint8_t* backData, uint8_t* backLen,
                         uint8_t* validBits = nullptr);

private:
    // i2c_master_bus_handle_t bus_;
    i2c_master_dev_handle_t dev_ = nullptr;
    uint8_t addr_;
    Uid uid_{};
};

namespace MFRC522Const {

// ---- Status codes (match Arduino MFRC522 library) --------------------------
enum StatusCode : uint8_t {
    STATUS_OK               = 0x01, // Success
    STATUS_ERROR            = 0x02, // Error in communication
    STATUS_COLLISION        = 0x03, // Collision detected
    STATUS_TIMEOUT          = 0x04, // Timeout in communication
    STATUS_NO_ROOM          = 0x05, // A buffer is not big enough
    STATUS_INTERNAL_ERROR   = 0x06, // Internal error in the code
    STATUS_INVALID          = 0x07, // Invalid argument
    STATUS_CRC_WRONG        = 0x08, // The CRC_A does not match
    STATUS_MIFARE_NACK      = 0x09  // A MIFARE PICC responded with NAK
};

    // static constexpr uint8_t STATUS_OK    = 0x00;
    // static constexpr uint8_t STATUS_ERROR = 0x01;
    // static constexpr uint8_t STATUS_INVALID    = 0x02; // 非法参数
/* ---------------- Page 0: Command and status (0x00~0x0F) ---------------- */
// 0x00 reserved
static constexpr uint8_t CommandReg     = 0x01; // starts/stops command execution
static constexpr uint8_t ComIEnReg      = 0x02; // interrupt enable bits
static constexpr uint8_t DivIEnReg      = 0x03; // interrupt enable bits
static constexpr uint8_t ComIrqReg      = 0x04; // interrupt request bits
static constexpr uint8_t DivIrqReg      = 0x05; // interrupt request bits
static constexpr uint8_t ErrorReg       = 0x06; // error status
static constexpr uint8_t Status1Reg     = 0x07; // communication status
static constexpr uint8_t Status2Reg     = 0x08; // receiver/transmitter status
static constexpr uint8_t FIFODataReg    = 0x09; // FIFO I/O (64 bytes)
static constexpr uint8_t FIFOLevelReg   = 0x0A; // FIFO stored bytes
static constexpr uint8_t WaterLevelReg  = 0x0B; // FIFO under/overflow water level
static constexpr uint8_t ControlReg     = 0x0C; // miscellaneous control
static constexpr uint8_t BitFramingReg  = 0x0D; // bit-oriented frames
static constexpr uint8_t CollReg        = 0x0E; // collision position on RF interface
// 0x0F reserved

/* ---------------- Page 1: Command (0x10~0x1F) ---------------- */
// 0x10 reserved
static constexpr uint8_t ModeReg        = 0x11; // general Tx/Rx modes
static constexpr uint8_t TxModeReg      = 0x12; // Tx data rate & framing
static constexpr uint8_t RxModeReg      = 0x13; // Rx data rate & framing
static constexpr uint8_t TxControlReg   = 0x14; // antenna driver pins TX1/TX2
static constexpr uint8_t TxASKReg       = 0x15; // ASK modulation
static constexpr uint8_t TxSelReg       = 0x16; // Tx source select
static constexpr uint8_t RxSelReg       = 0x17; // Rx settings select
static constexpr uint8_t RxThresholdReg = 0x18; // bit decoder thresholds
static constexpr uint8_t DemodReg       = 0x19; // demodulator settings
// 0x1A reserved
// 0x1B reserved
static constexpr uint8_t MfTxReg        = 0x1C; // MIFARE Tx parameters
static constexpr uint8_t MfRxReg        = 0x1D; // MIFARE Rx parameters
// 0x1E reserved
static constexpr uint8_t SerialSpeedReg = 0x1F; // UART speed

/* ---------------- Page 2: Configuration (0x20~0x2F) ---------------- */
// 0x20 reserved
static constexpr uint8_t CRCResultRegH    = 0x21; // CRC result MSB
static constexpr uint8_t CRCResultRegL    = 0x22; // CRC result LSB
// 0x23 reserved
static constexpr uint8_t ModWidthReg      = 0x24; // ModWidth
// 0x25 reserved
static constexpr uint8_t RFCfgReg         = 0x26; // receiver gain config
static constexpr uint8_t GsNReg           = 0x27; // TX1/TX2 conductance (modulation)
static constexpr uint8_t CWGsPReg         = 0x28; // p-driver conductance (no modulation)
static constexpr uint8_t ModGsPReg        = 0x29; // p-driver conductance (modulation)
static constexpr uint8_t TModeReg         = 0x2A; // internal timer settings
static constexpr uint8_t TPrescalerReg    = 0x2B; // timer prescaler (low 8 bits; high 4 bits in TModeReg)
static constexpr uint8_t TReloadRegH      = 0x2C; // timer reload MSB
static constexpr uint8_t TReloadRegL      = 0x2D; // timer reload LSB
static constexpr uint8_t TCounterValueRegH= 0x2E; // timer value MSB
static constexpr uint8_t TCounterValueRegL= 0x2F; // timer value LSB

/* ---------------- Page 3: Test (0x30~0x3F) ---------------- */
// 0x30 reserved
static constexpr uint8_t TestSel1Reg    = 0x31;
static constexpr uint8_t TestSel2Reg    = 0x32;
static constexpr uint8_t TestPinEnReg   = 0x33;
static constexpr uint8_t TestPinValueReg= 0x34;
static constexpr uint8_t TestBusReg     = 0x35;
static constexpr uint8_t AutoTestReg    = 0x36;
static constexpr uint8_t VersionReg     = 0x37;
static constexpr uint8_t AnalogTestReg  = 0x38;
static constexpr uint8_t TestDAC1Reg    = 0x39;
static constexpr uint8_t TestDAC2Reg    = 0x3A;
static constexpr uint8_t TestADCReg     = 0x3B;
// 0x3C ~ 0x3F reserved

/* ---------------- PCD (RC522) command codes ---------------- */
static constexpr uint8_t PCD_Idle              = 0x00;
static constexpr uint8_t PCD_Mem               = 0x01;
static constexpr uint8_t PCD_GenerateRandomID  = 0x02;
static constexpr uint8_t PCD_CalcCRC           = 0x03;
static constexpr uint8_t PCD_Transmit          = 0x04;
static constexpr uint8_t PCD_NoCmdChange       = 0x07;
static constexpr uint8_t PCD_Receive           = 0x08;
static constexpr uint8_t PCD_Transceive        = 0x0C;
static constexpr uint8_t PCD_MFAuthent         = 0x0E;
static constexpr uint8_t PCD_SoftReset         = 0x0F;

/* ---------------- RxGain masks (RFCfgReg[6:4]) ---------------- */
// 表示值应写入 RFCfgReg 的高 3 位（与寄存器其它位按需合成）
static constexpr uint8_t RxGain_18dB   = (0x00 << 4);
static constexpr uint8_t RxGain_23dB   = (0x01 << 4);
static constexpr uint8_t RxGain_18dB_2 = (0x02 << 4);
static constexpr uint8_t RxGain_23dB_2 = (0x03 << 4);
static constexpr uint8_t RxGain_33dB   = (0x04 << 4); // 常用默认
static constexpr uint8_t RxGain_38dB   = (0x05 << 4);
static constexpr uint8_t RxGain_43dB   = (0x06 << 4);
static constexpr uint8_t RxGain_48dB   = (0x07 << 4);
static constexpr uint8_t RxGain_min    = RxGain_18dB;
static constexpr uint8_t RxGain_avg    = RxGain_33dB;
static constexpr uint8_t RxGain_max    = RxGain_48dB;

/* ---------------- PICC command codes ---------------- */
static constexpr uint8_t PICC_CMD_REQA           = 0x26; // 7-bit
static constexpr uint8_t PICC_CMD_WUPA           = 0x52; // 7-bit
static constexpr uint8_t PICC_CMD_CT             = 0x88; // Cascade Tag
static constexpr uint8_t PICC_CMD_SEL_CL1        = 0x93;
static constexpr uint8_t PICC_CMD_SEL_CL2        = 0x95;
static constexpr uint8_t PICC_CMD_SEL_CL3        = 0x97;
static constexpr uint8_t PICC_CMD_HLTA           = 0x50;
static constexpr uint8_t PICC_CMD_MF_AUTH_KEY_A  = 0x60;
static constexpr uint8_t PICC_CMD_MF_AUTH_KEY_B  = 0x61;
static constexpr uint8_t PICC_CMD_MF_READ        = 0x30;
static constexpr uint8_t PICC_CMD_MF_WRITE       = 0xA0;
static constexpr uint8_t PICC_CMD_MF_DECREMENT   = 0xC0;
static constexpr uint8_t PICC_CMD_MF_INCREMENT   = 0xC1;
static constexpr uint8_t PICC_CMD_MF_RESTORE     = 0xC2;
static constexpr uint8_t PICC_CMD_MF_TRANSFER    = 0xB0;
static constexpr uint8_t PICC_CMD_UL_WRITE       = 0xA2;

/* ---------------- Misc ---------------- */
static constexpr uint8_t MF_ACK      = 0x0A; // 4-bit ACK for Classic
static constexpr uint8_t MF_KEY_SIZE = 6;
static constexpr uint8_t FIFO_SIZE   = 64;

} // namespace MFRC522Const



// // 常量（寄存器/命令）
// namespace MFRC522Const {
//     // Page 0: Command & status
//     static constexpr uint8_t CommandReg     = 0x01;
//     static constexpr uint8_t ComIEnReg      = 0x02;
//     static constexpr uint8_t DivIEnReg      = 0x03;
//     static constexpr uint8_t ComIrqReg      = 0x04;
//     static constexpr uint8_t DivIrqReg      = 0x05;
//     static constexpr uint8_t ErrorReg       = 0x06;
//     static constexpr uint8_t Status1Reg     = 0x07;
//     static constexpr uint8_t Status2Reg     = 0x08;
//     static constexpr uint8_t FIFODataReg    = 0x09;
//     static constexpr uint8_t FIFOLevelReg   = 0x0A;
//     static constexpr uint8_t ControlReg     = 0x0C;
//     static constexpr uint8_t BitFramingReg  = 0x0D;
//     static constexpr uint8_t ModeReg        = 0x11;
//     static constexpr uint8_t TxModeReg      = 0x12;
//     static constexpr uint8_t RxModeReg      = 0x13;
//     static constexpr uint8_t TxControlReg   = 0x14;
//     static constexpr uint8_t TxASKReg       = 0x15;
//     static constexpr uint8_t CRCResultRegH  = 0x21;
//     static constexpr uint8_t CRCResultRegL  = 0x22;
//     static constexpr uint8_t TModeReg       = 0x2A;
//     static constexpr uint8_t TPrescalerReg  = 0x2B;
//     static constexpr uint8_t TReloadRegH    = 0x2C;
//     static constexpr uint8_t TReloadRegL    = 0x2D;
//     static constexpr uint8_t VersionReg     = 0x37;

//     // Commands
//     static constexpr uint8_t PCD_Idle       = 0x00;
//     static constexpr uint8_t PCD_Mem        = 0x01;
//     static constexpr uint8_t PCD_GenerateRandomID = 0x02;
//     static constexpr uint8_t PCD_CalcCRC    = 0x03;
//     static constexpr uint8_t PCD_Transmit   = 0x04;
//     static constexpr uint8_t PCD_NoCmdChange= 0x07;
//     static constexpr uint8_t PCD_Receive    = 0x08;
//     static constexpr uint8_t PCD_Transceive = 0x0C;
//     static constexpr uint8_t PCD_MFAuthent  = 0x0E;
//     static constexpr uint8_t PCD_SoftReset  = 0x0F;

//     // PICC commands
//     static constexpr uint8_t PICC_CMD_REQA  = 0x26; // 7-bit
//     static constexpr uint8_t PICC_CMD_WUPA  = 0x52; // 7-bit
//     static constexpr uint8_t PICC_ANTICOLL_CL1[2] = {0x93, 0x20};
//     static constexpr uint8_t PICC_SEL_CL1   = 0x93;
//     static constexpr uint8_t PICC_CMD_SEL   = 0x70;

//     // Status/error
//     static constexpr uint8_t STATUS_OK      = 0x00;
//     static constexpr uint8_t STATUS_ERROR   = 0x01;

//     // Auth
//     static constexpr uint8_t PICC_CMD_MF_AUTH_KEY_A = 0x60;
//     static constexpr uint8_t PICC_CMD_MF_AUTH_KEY_B = 0x61;

//     static constexpr uint8_t PICC_CMD_MF_WRITE = 0xA0; // 写块命令
//     static constexpr uint8_t STATUS_INVALID    = 0x02; // 非法参数
//     static constexpr uint8_t PICC_CMD_UL_WRITE = 0xA2; // Ultralight/NTAG 写1页(4B)

// }
