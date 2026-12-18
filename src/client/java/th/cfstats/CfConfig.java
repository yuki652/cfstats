package th.cfstats;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

/**
 * ตั้งค่าทั้งหมดอยู่ในไฟล์ .minecraft/config/cfstats/config.json
 * แก้ไฟล์แล้วพิมพ์ /cfstats reload ในเกมได้เลย
 *
 * รูปแบบ regex:
 *  - ใช้ (?<amount>...) จับจำนวนเงิน เช่น 1,000 / 2.5k / 50m
 *  - ใส่ {player} แทนชื่อในเกมของเราได้
 *  - {amount} จะถูกแทนเป็น regex จำนวนเงินมาตรฐานให้อัตโนมัติ
 */
public class CfConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

	public boolean hudEnabled = true;
	public int hudX = 4;
	public int hudY = 4;

	/** เปอร์เซ็นต์ภาษีที่เซิร์ฟหักจากเงินที่ชนะ (ถ้ามี) เช่น 5 = หัก 5% */
	public double taxPercent = 0;

	/** โหมด debug: บันทึกทุกข้อความแชทลงไฟล์ config/cfstats/debug.log เพื่อดูรูปแบบข้อความจริง */
	public boolean debug = false;

	/** ข้อความต้องมีคำใดคำหนึ่งในนี้ (ไม่สนตัวพิมพ์เล็ก/ใหญ่) ถึงจะถูกนำไปตรวจผล */
	public List<String> keywords = new ArrayList<>(List.of(
			"coinflip", "coin flip", "[cf]", "cf ", "โยนเหรียญ", "หัวก้อย", "หัว-ก้อย"));

	/** regex ข้อความที่แปลว่า "เราชนะ" */
	public List<String> winPatterns = new ArrayList<>(List.of(
			"(?i)\\byou\\s+won\\b.*?{amount}",
			"(?i){player}\\s+(?:has\\s+)?won\\b.*?{amount}",
			"คุณชนะ.*?{amount}",
			"{player}\\s*ชนะ.*?{amount}"));

	/** regex ข้อความที่แปลว่า "เราแพ้" */
	public List<String> losePatterns = new ArrayList<>(List.of(
			"(?i)\\byou\\s+lost\\b.*?{amount}",
			"(?i){player}\\s+(?:has\\s+)?lost\\b.*?{amount}",
			"คุณแพ้.*?{amount}",
			"{player}\\s*แพ้.*?{amount}"));

	/** คำที่หมายถึงหัว / ก้อย ในข้อความผล */
	public List<String> headsWords = new ArrayList<>(List.of("หัว", "heads", "head"));
	public List<String> tailsWords = new ArrayList<>(List.of("ก้อย", "tails", "tail"));

	// ---------------------------------------------------------------------

	private static Path dir() {
		return net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("cfstats");
	}

	public static Path debugLog() {
		return dir().resolve("debug.log");
	}

	public static Path statsFile() {
		return dir().resolve("stats.json");
	}

	public static CfConfig load() {
		Path file = dir().resolve("config.json");
		try {
			Files.createDirectories(dir());
			if (Files.exists(file)) {
				CfConfig cfg = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), CfConfig.class);
				if (cfg != null) {
					cfg.save(); // เติมค่าใหม่ที่อาจยังไม่มีในไฟล์เก่า
					return cfg;
				}
			}
		} catch (Exception e) {
			CfStatsClient.LOGGER.error("[CF Stats] อ่าน config ไม่ได้ ใช้ค่าเริ่มต้นแทน", e);
		}
		CfConfig cfg = new CfConfig();
		cfg.save();
		return cfg;
	}

	public void save() {
		try {
			Files.createDirectories(dir());
			Files.writeString(dir().resolve("config.json"), GSON.toJson(this), StandardCharsets.UTF_8);
		} catch (IOException e) {
			CfStatsClient.LOGGER.error("[CF Stats] บันทึก config ไม่ได้", e);
		}
	}

	static Gson gson() {
		return GSON;
	}
}
