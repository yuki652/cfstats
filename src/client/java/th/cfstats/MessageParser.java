package th.cfstats;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** อ่านข้อความแชท แล้วแยกว่าเป็นผล /cf ของเราไหม ชนะ/แพ้ เท่าไหร่ ออกหัวหรือก้อย */
public class MessageParser {
	/** จำนวนเงิน: 100 / 1,000 / 2.5k / 50m / 1.2b / 50M */
	// lookbehind กันไม่ให้ไปจับตัวเลขในชื่อผู้เล่น เช่น Bob99
	public static final String AMOUNT_REGEX = "(?<![\\p{L}\\d_.])(?<amount>\\d[\\d,]*(?:\\.\\d+)?\\s*[kKmMbB]?)(?![A-Za-z])";

	private static final Pattern FORMAT_CODES = Pattern.compile("§.");

	public enum Outcome { WIN, LOSE }

	public record Result(Outcome outcome, double amount) {}

	private final CfConfig config;
	private final List<Pattern> win = new ArrayList<>();
	private final List<Pattern> lose = new ArrayList<>();
	private String compiledFor = null;
	public final List<String> errors = new ArrayList<>();

	public MessageParser(CfConfig config) {
		this.config = config;
	}

	/** คอมไพล์ regex ใหม่ (เรียกเมื่อชื่อผู้เล่นเปลี่ยนหรือ reload config) */
	public void compile(String playerName) {
		String name = playerName == null ? "" : playerName;
		if (name.equals(compiledFor)) return;
		compiledFor = name;
		errors.clear();
		compileInto(config.winPatterns, win, name);
		compileInto(config.losePatterns, lose, name);
	}

	public void invalidate() {
		compiledFor = null;
	}

	private void compileInto(List<String> src, List<Pattern> dst, String name) {
		dst.clear();
		for (String p : src) {
			if (name.isEmpty() && p.contains("{player}")) continue;
			String re = p.replace("{player}", Pattern.quote(name)).replace("{amount}", AMOUNT_REGEX);
			try {
				dst.add(Pattern.compile(re));
			} catch (PatternSyntaxException e) {
				errors.add(p + " -> " + e.getDescription());
			}
		}
	}

	public static String clean(String raw) {
		return FORMAT_CODES.matcher(raw).replaceAll("").trim();
	}

	public boolean isCoinflipMessage(String text) {
		String lower = text.toLowerCase(Locale.ROOT);
		for (String k : config.keywords) {
			if (!k.isEmpty() && lower.contains(k.toLowerCase(Locale.ROOT))) return true;
		}
		return false;
	}

	public Result parseOutcome(String text) {
		Result r = match(win, text, Outcome.WIN);
		return r != null ? r : match(lose, text, Outcome.LOSE);
	}

	private static Result match(List<Pattern> patterns, String text, Outcome outcome) {
		for (Pattern p : patterns) {
			Matcher m = p.matcher(text);
			if (m.find()) {
				double amount = 0;
				try {
					amount = parseAmount(m.group("amount"));
				} catch (IllegalArgumentException ignored) {
					// pattern ไม่มีกลุ่ม amount ก็ยังนับชนะ/แพ้ได้ แค่ไม่มีจำนวนเงิน
				}
				return new Result(outcome, amount);
			}
		}
		return null;
	}

	/** คืน Boolean.TRUE = หัว, FALSE = ก้อย, null = ไม่พบ (หรือพบทั้งคู่) */
	public Boolean parseSide(String text) {
		String lower = text.toLowerCase(Locale.ROOT);
		boolean h = containsWord(lower, config.headsWords);
		boolean t = containsWord(lower, config.tailsWords);
		if (h == t) return null;
		return h;
	}

	private static boolean containsWord(String lower, List<String> words) {
		for (String w : words) {
			if (w.isEmpty()) continue;
			String wl = w.toLowerCase(Locale.ROOT);
			// คำภาษาอังกฤษต้องเป็นคำเต็ม (กัน "head" ไปเจอใน "ahead"), ภาษาไทยไม่มีช่องว่างจึงหาแบบ contains
			if (wl.matches("[a-z]+")) {
				if (Pattern.compile("\\b" + wl + "\\b").matcher(lower).find()) return true;
			} else if (lower.contains(wl)) {
				return true;
			}
		}
		return false;
	}

	public static double parseAmount(String s) {
		if (s == null) return 0;
		String t = s.replace(",", "").replace(" ", "").toLowerCase(Locale.ROOT);
		double mult = 1;
		if (t.endsWith("k")) mult = 1e3;
		else if (t.endsWith("m")) mult = 1e6;
		else if (t.endsWith("b")) mult = 1e9;
		if (mult != 1) t = t.substring(0, t.length() - 1);
		try {
			return Double.parseDouble(t) * mult;
		} catch (NumberFormatException e) {
			return 0;
		}
	}

	public static String formatAmount(double v) {
		double a = Math.abs(v);
		String sign = v < 0 ? "-" : "";
		if (a >= 1e9) return sign + trim(a / 1e9) + "b";
		if (a >= 1e6) return sign + trim(a / 1e6) + "m";
		if (a >= 1e3) return sign + trim(a / 1e3) + "k";
		return sign + trim(a);
	}

	private static String trim(double v) {
		String s = String.format(Locale.ROOT, "%.2f", v);
		s = s.replaceAll("0+$", "");
		return s.endsWith(".") ? s.substring(0, s.length() - 1) : s;
	}
}
