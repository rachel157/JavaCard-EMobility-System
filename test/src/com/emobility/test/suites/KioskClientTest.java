package com.emobility.test.suites;

import com.emobility.applet.ApduConstants;
import com.emobility.kiosk.api.MiniJson;
import com.emobility.kiosk.client.EMobilityCardClient;
import com.emobility.kiosk.store.StationStore;
import com.emobility.kiosk.transport.JCardSimTransport;
import com.emobility.test.TestContext;
import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class KioskClientTest {
    @SuppressWarnings("unchecked")
    public static void runAll(final TestContext ctx) {
        ctx.startSuite("KioskClientTest");

        ctx.run("MiniJson round-trip with Vietnamese UTF-8, nested structures, and escaping", new Runnable() {
            @Override
            public void run() {
                Map<String, Object> root = new LinkedHashMap<String, Object>();
                root.put("name", "Phạm Viết \"Hùng\"");
                root.put("balance", 250000L);
                root.put("ok", Boolean.TRUE);
                root.put("note", null);
                root.put("tags", Arrays.<Object>asList("VIP", "Xe điện", 42L, Boolean.FALSE));

                String json = MiniJson.stringify(root);
                Map<String, Object> parsed = (Map<String, Object>) MiniJson.parse(json);
                ctx.assertEquals("Phạm Viết \"Hùng\"", parsed.get("name"), "Vietnamese + escaped quote");
                ctx.assertEquals(250000L, ((Number) parsed.get("balance")).longValue(), "number");
                ctx.assertEquals(Boolean.TRUE, parsed.get("ok"), "boolean");
                ctx.assertEquals(null, parsed.get("note"), "null");
                List<Object> tags = (List<Object>) parsed.get("tags");
                ctx.assertEquals(4, tags.size(), "list length");
                ctx.assertEquals("Xe điện", tags.get(1), "list UTF-8 element");
            }
        });

        ctx.run("EMobilityCardClient full flow over jCardSim with RSA verification and UTF-8 validation", new Runnable() {
            @Override
            public void run() {
                try {
                    File tmpStore = Files.createTempFile("emobility-store-", ".json").toFile();
                    tmpStore.delete();
                    tmpStore.deleteOnExit();

                    JCardSimTransport transport = new JCardSimTransport();
                    transport.connect(null);
                    StationStore store = new StationStore(tmpStore.toPath());
                    EMobilityCardClient client = new EMobilityCardClient(transport, store);

                    Map<String, Object> sample = client.issueQuickSampleCard(ApduConstants.TIER_MONTHLY);
                    ctx.assertTrue(((Boolean) sample.get("rsaVerified")).booleanValue(), "initial top-up RSA verified");

                    // Review Focus #1: reject >64 UTF-8 bytes client-side before sending APDU
                    boolean threw = false;
                    try {
                        client.setProfile("KH-1", "Nguyễn Trần Hoàng Phương Thảo Đặng Thị Minh Ánh Việt Nam", "01/01/2000", "123456789012");
                    } catch (IllegalArgumentException expected) {
                        threw = true;
                    }
                    ctx.assertTrue(threw, "oversized UTF-8 fullName throws IllegalArgumentException");

                    client.verifyPin("123456");
                    Map<String, Object> profile = client.getProfile();
                    ctx.assertEquals("KH-2026-001", profile.get("customerId"), "sample customerId");

                    byte[] jpeg = client.downloadAvatar();
                    ctx.assertTrue(jpeg.length > 500 && jpeg.length <= 6144, "sample JPEG size in range");
                    ctx.assertEquals(0xFF, jpeg[0] & 0xFF, "JPEG SOI byte 0");
                    ctx.assertEquals(0xD8, jpeg[1] & 0xFF, "JPEG SOI byte 1");

                    Map<String, Object> rent = client.rentVehicle("EV-HN-001", "BAT-2026-0001");
                    ctx.assertEquals("VERIFIED", rent.get("verificationStatus"), "rent RSA VERIFIED");

                    Map<String, Object> swap = client.swapBattery("BAT-2026-0001", 15, "BAT-2026-0006");
                    ctx.assertEquals("VERIFIED", swap.get("verificationStatus"), "swap RSA VERIFIED");
                    ctx.assertEquals(10L, ((Number) swap.get("pointsAwarded")).longValue(), "+10 Eco-Points");

                    Map<String, Object> redeem = client.redeemPoints(10L);
                    ctx.assertEquals("VERIFIED", redeem.get("verificationStatus"), "redeem RSA VERIFIED");
                    ctx.assertEquals(10_000L, ((Number) redeem.get("vndAdded")).longValue(), "+10,000 VND");

                    // 1 hour = 4 blocks * 5,000 = 20,000 gross -> Monthly -20% = 16,000 final
                    Map<String, Object> ret = client.returnVehicle(3600L, false);
                    ctx.assertEquals("VERIFIED", ret.get("verificationStatus"), "return RSA VERIFIED");
                    ctx.assertEquals(20_000L, ((Number) ret.get("grossFee")).longValue(), "gross 20k");
                    ctx.assertEquals(16_000L, ((Number) ret.get("finalFee")).longValue(), "Monthly 16k");
                    ctx.assertEquals(194_000L, ((Number) ret.get("newBalance")).longValue(), "200k + 10k - 16k = 194k");

                    List<Map<String, Object>> logs = client.getTxLogs();
                    ctx.assertEquals(4, logs.size(), "4 logged transactions");
                    ctx.assertTrue(client.getTraces().size() > 5, "APDU traces recorded");

                    // Review Focus #5: Unknown card UID in fresh StationStore reports UNREGISTERED_CARD cleanly
                    File emptyStoreFile = Files.createTempFile("emobility-empty-", ".json").toFile();
                    emptyStoreFile.delete();
                    emptyStoreFile.deleteOnExit();
                    StationStore emptyStore = new StationStore(emptyStoreFile.toPath());
                    EMobilityCardClient client2 = new EMobilityCardClient(transport, emptyStore);
                    Map<String, Object> topupUnreg = client2.topUp(10_000L, false);
                    ctx.assertEquals("UNREGISTERED_CARD", topupUnreg.get("verificationStatus"), "missing PublicKey reports UNREGISTERED_CARD");
                    ctx.assertFalse(((Boolean) topupUnreg.get("rsaVerified")).booleanValue(), "rsaVerified false when unregistered");

                    // Disconnect + reconnect wipes transient authFlags
                    transport.disconnect();
                    transport.connect(null);
                    Map<String, Object> statusAfterReconn = client.getCardStatus();
                    ctx.assertEquals(0L, ((Number) statusAfterReconn.get("authFlags")).longValue(), "disconnect wipes transient session");
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            }
        });

        ctx.run("Regression #4 & #6: rejects out-of-range uint32/SoC/tier inputs and oversized avatar before burning issuance", new Runnable() {
            @Override
            public void run() {
                try {
                    File tmpStore = Files.createTempFile("emobility-reg-", ".json").toFile();
                    tmpStore.delete();
                    tmpStore.deleteOnExit();

                    JCardSimTransport transport = new JCardSimTransport();
                    transport.connect(null);
                    StationStore store = new StationStore(tmpStore.toPath());
                    EMobilityCardClient client = new EMobilityCardClient(transport, store);

                    // Regression #6: oversized avatar (8177B) must fail BEFORE ISSUE_CARD sets isIssued=true
                    boolean threwAvatar = false;
                    try {
                        client.issueCard(0, "123456", "87654321", "KH-1", "Test", "01/01/2000", "123456789012", new byte[8177]);
                    } catch (IllegalArgumentException expected) {
                        threwAvatar = true;
                    }
                    ctx.assertTrue(threwAvatar, "oversized avatar rejected in issueCard");
                    ctx.assertEquals(Boolean.FALSE, client.getCardStatus().get("isIssued"), "card MUST remain unissued after validation failure");

                    // Invalid tier = 256 must fail before wrapping to 0
                    boolean threwTier = false;
                    try {
                        client.issueCard(256, "123456", "87654321", "KH-1", "Test", "01/01/2000", "123456789012", null);
                    } catch (IllegalArgumentException expected) {
                        threwTier = true;
                    }
                    ctx.assertTrue(threwTier, "tier=256 rejected");

                    // Issue validly and test topUp > uint32 max, redeemPoints > uint32 max, swapBattery SoC=276
                    client.issueCard(0, "123456", "87654321", "KH-1", "Test", "01/01/2000", "123456789012", null);
                    client.verifyPin("123456");

                    boolean threwTopup = false;
                    try {
                        client.topUp(4_295_067_296L, false);
                    } catch (IllegalArgumentException expected) {
                        threwTopup = true;
                    }
                    ctx.assertTrue(threwTopup, "topUp(2^32 + 100k) rejected instead of wrapping");

                    boolean threwRedeem = false;
                    try {
                        client.redeemPoints(4_294_967_300L);
                    } catch (IllegalArgumentException expected) {
                        threwRedeem = true;
                    }
                    ctx.assertTrue(threwRedeem, "redeemPoints(>uint32) rejected");

                    boolean threwSoc = false;
                    try {
                        client.swapBattery("BAT-1", 276, "BAT-2");
                    } catch (IllegalArgumentException expected) {
                        threwSoc = true;
                    }
                    ctx.assertTrue(threwSoc, "swapBattery(soc=276) rejected instead of wrapping to 20");
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            }
        });
    }
}
