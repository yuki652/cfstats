package th.cfstats;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** ตัวเลขสถิติทั้งหมด บันทึกลง config/cfstats/stats.json ทุกครั้งที่มีผลใหม่ */
public class CfStats {
	public long heads;
	public long tails;
	public long wins;
	public long losses;
	public double profit;
	public double biggestBet;
	public double biggestWin;
	public double biggestLoss;
	/** บวก = ชนะติดกัน, ลบ = แพ้ติดกัน */
	public int streak;
	public int bestWinStreak;
	public int worstLoseStreak;

	public long flips() {
		return wins + losses;
	}

	public void recordWin(double bet, double netGain) {
		wins++;
		profit += netGain;
		biggestBet = Math.max(biggestBet, bet);
		biggestWin = Math.max(biggestWin, netGain);
		streak = streak > 0 ? streak + 1 : 1;
		bestWinStreak = Math.max(bestWinStreak, streak);
	}

	public void recordLoss(double bet) {
		losses++;
		profit -= bet;
		biggestBet = Math.max(biggestBet, bet);
		biggestLoss = Math.max(biggestLoss, bet);
		streak = streak < 0 ? streak - 1 : -1;
		worstLoseStreak = Math.max(worstLoseStreak, -streak);
	}

	public void recordSide(boolean isHeads) {
		if (isHeads) heads++;
		else tails++;
	}

	public static CfStats load() {
		try {
			if (Files.exists(CfConfig.statsFile())) {
				CfStats s = CfConfig.gson().fromJson(Files.readString(CfConfig.statsFile(), StandardCharsets.UTF_8), CfStats.class);
				if (s != null) return s;
			}
		} catch (Exception e) {
			CfStatsClient.LOGGER.error("[CF Stats] อ่าน stats ไม่ได้ เริ่มใหม่", e);
		}
		return new CfStats();
	}

	public void save() {
		try {
			Files.createDirectories(CfConfig.statsFile().getParent());
			Files.writeString(CfConfig.statsFile(), CfConfig.gson().toJson(this), StandardCharsets.UTF_8);
		} catch (Exception e) {
			CfStatsClient.LOGGER.error("[CF Stats] บันทึก stats ไม่ได้", e);
		}
	}
}
