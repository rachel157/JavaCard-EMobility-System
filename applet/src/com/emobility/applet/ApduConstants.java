package com.emobility.applet;

public final class ApduConstants {
    public static final byte CLA = (byte) 0x80;

    // System & Crypto Proof
    public static final byte INS_GET_CARD_STATUS = (byte) 0x01;
    public static final byte INS_ISSUE_CARD = (byte) 0x02;
    public static final byte INS_LOGOUT = (byte) 0x03;
    public static final byte INS_GET_PUBLIC_KEY = (byte) 0x04;
    public static final byte INS_GET_CRYPTO_PROOF = (byte) 0x05;

    // PIN / PUK Authentication
    public static final byte INS_VERIFY_PIN = (byte) 0x10;
    public static final byte INS_CHANGE_PIN = (byte) 0x11;
    public static final byte INS_VERIFY_PUK = (byte) 0x12;
    public static final byte INS_UNBLOCK_PUK = (byte) 0x13;

    // Profile, Tier & Portrait
    public static final byte INS_SET_PROFILE = (byte) 0x20;
    public static final byte INS_GET_PROFILE = (byte) 0x21;
    public static final byte INS_SET_TIER = (byte) 0x22;
    public static final byte INS_AVATAR_UPLOAD_INIT = (byte) 0x23;
    public static final byte INS_AVATAR_UPLOAD_CHUNK = (byte) 0x24;
    public static final byte INS_AVATAR_INFO = (byte) 0x25;
    public static final byte INS_AVATAR_DOWNLOAD_CHUNK = (byte) 0x26;

    // E-Mobility Rental & Battery Swap
    public static final byte INS_GET_RENTAL_STATE = (byte) 0x30;
    public static final byte INS_RENT_VEHICLE = (byte) 0x31;
    public static final byte INS_SWAP_BATTERY = (byte) 0x32;
    public static final byte INS_RETURN_VEHICLE = (byte) 0x33;

    // Wallet, Eco-Points & On-Card Transaction Log
    public static final byte INS_TOP_UP = (byte) 0x40;
    public static final byte INS_REDEEM_POINTS = (byte) 0x41;
    public static final byte INS_GET_TX_LOGS = (byte) 0x42;

    // Card Tiers
    public static final byte TIER_STANDARD = (byte) 0x00;
    public static final byte TIER_MONTHLY = (byte) 0x01;
    public static final byte TIER_VIP = (byte) 0x02;

    // Rental Status
    public static final byte RENTAL_IDLE = (byte) 0x00;
    public static final byte RENTAL_ACTIVE = (byte) 0x01;

    // Transaction Types (On-Card Log & RSA Receipt Tags)
    public static final byte TX_TOP_UP = (byte) 0x01;
    public static final byte TX_RENTAL_PAY = (byte) 0x02;
    public static final byte TX_BATTERY_SWAP = (byte) 0x03;
    public static final byte TX_REDEEM_POINTS = (byte) 0x04;
    public static final byte TX_RENT_VEHICLE = (byte) 0x05;

    // Auth Flag Bitmask in GET_CARD_STATUS
    public static final byte AUTH_USER_PIN = (byte) 0x01;
    public static final byte AUTH_ADMIN_PUK = (byte) 0x02;
    public static final byte AUTH_MK_UNLOCKED = (byte) 0x04;

    // Simulated Power-Tear / Atomic Rollback Trigger
    public static final byte P1_SIMULATE_ABORT = (byte) 0xFF;

    // Custom & Standard Status Words
    public static final short SW_AUTH_REQUIRED = (short) 0x6982;
    public static final short SW_PIN_LOCKED = (short) 0x6983;
    public static final short SW_CONDITIONS_NOT_SATISFIED = (short) 0x6985;
    public static final short SW_FILE_FULL = (short) 0x6A84;
    public static final short SW_REF_DATA_NOT_FOUND = (short) 0x6A88;
    public static final short SW_INSUFFICIENT_BALANCE = (short) 0x6A90;
    public static final short SW_BATTERY_MISMATCH = (short) 0x6A91;
    public static final short SW_INSUFFICIENT_POINTS = (short) 0x6A92;
    public static final short SW_TX_ABORTED = (short) 0x6F01;

    // Security & Buffer Limits
    public static final byte PIN_TRY_LIMIT = (byte) 3;
    public static final byte PIN_MIN_LEN = (byte) 4;
    public static final byte PIN_MAX_LEN = (byte) 8;
    public static final byte PUK_TRY_LIMIT = (byte) 5;
    public static final byte PUK_LEN = (byte) 8;

    public static final short CARD_UID_LEN = (short) 8;
    public static final short AES_KEY_LEN = (short) 16;
    public static final short AES_BLOCK_LEN = (short) 16;
    public static final short CHALLENGE_LEN = (short) 16;
    public static final short RSA_SIG_LEN = (short) 128;

    public static final short MAX_CUSTOMER_ID_LEN = (short) 20;
    public static final short MAX_FULL_NAME_LEN = (short) 64;
    public static final short MAX_DOB_LEN = (short) 12;
    public static final short MAX_ID_NUMBER_LEN = (short) 20;
    public static final short PROFILE_PLAIN_MAX_LEN = (short) 120;
    public static final short PROFILE_CIPHER_MAX_LEN = (short) 144;

    public static final short AVATAR_MAX_CIPHER_LEN = (short) 8192;
    public static final short AVATAR_MAX_PLAIN_LEN = (short) 8176;
    public static final short AVATAR_CHUNK_SIZE = (short) 192;

    public static final short MAX_VEHICLE_ID_LEN = (short) 16;
    public static final short MAX_BATTERY_SERIAL_LEN = (short) 16;

    // Business Parameters (On-Card Constants)
    public static final short BLOCK_SECONDS = (short) 900;
    public static final short RATE_PER_BLOCK_VND = (short) 5000;
    public static final byte ECO_SOC_THRESHOLD = (byte) 15;
    public static final short ECO_POINTS_PER_SWAP = (short) 10;
    public static final short VND_PER_ECO_POINT = (short) 1000;

    // 50,000,000 VND = 0x02FAF080
    public static final byte[] MAX_BALANCE_BYTES = {
        (byte) 0x02, (byte) 0xFA, (byte) 0xF0, (byte) 0x80
    };

    // 10,000 VND = 0x00002710
    public static final byte[] MIN_RENT_BALANCE_BYTES = {
        (byte) 0x00, (byte) 0x00, (byte) 0x27, (byte) 0x10
    };

    // Transaction Log Ring Buffer
    public static final byte TX_LOG_CAPACITY = (byte) 5;
    public static final short TX_LOG_ENTRY_SIZE = (short) 13;

    private ApduConstants() {
    }
}
