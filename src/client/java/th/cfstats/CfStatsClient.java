package th.cfstats;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;

public class CfStatsClient implements ClientModInitializer {
	public static final String MOD_ID = "cfstats";
	public static final Logger LOGGER = LoggerFactory.getLogger("CF Stats");

	/** ข้อความผลกับข้อความหัว/ก้อยอาจมาแยกกัน ถ้าห่างกันไม่เกินนี้ถือเป็นตาเดียวกัน */
	private static final long PAIR_WINDOW_MS = 5000;

	private static final int COLOR_BG = 0x90000000;
	private static final int COLOR_TITLE = 0xFFFFD700;
	private static final int COLOR_TEXT = 0xFFFFFFFF;
	private static final int COLOR_GREEN = 0xFF55FF55;
	private static final int COLOR_RED = 0xFFFF5555;
	private static final int COLOR_GRAY = 0xFFAAAAAA;

	private static CfConfig config;
	private static CfStats stats;
	private static MessageParser parser;

	// จับคู่ข้อความหัว/ก้อยกับผลชนะ/แพ้
	private static Boolean pendingSide = null;
	private static long pendingSideAt = 0;
	private static long flipAwaitingSideAt = 0;

	@Override
	public void onInitializeClient() {
		config = CfConfig.load();
		stats = CfStats.load();
		parser = new MessageParser(config);

		ClientReceiveMessageEvents.GAME.register((message, overlay) -> onMessage(message, overlay ? "actionbar" : "game"));
		ClientReceiveMessageEvents.CHAT.register((message, signed, sender, type, time) -> onMessage(message, "chat"));

		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(MOD_ID, "hud"), CfStatsClient::renderHud);

		ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) -> dispatcher.register(
				ClientCommands.literal("cfstats")
						.executes(CfStatsClient::cmdShow)
						.then(ClientCommands.literal("hud").executes(ctx -> {
							config.hudEnabled = !config.hudEnabled;
							config.save();
							return feedback(ctx, "HUD: " + (config.hudEnabled ? "เปิด" : "ปิด"));
						}))
						.then(ClientCommands.literal("pos")
								.then(ClientCommands.argument("x", IntegerArgumentType.integer(0))
										.then(ClientCommands.argument("y", IntegerArgumentType.integer(0)).executes(ctx -> {
											config.hudX = IntegerArgumentType.getInteger(ctx, "x");
											config.hudY = IntegerArgumentType.getInteger(ctx, "y");
											config.save();
											return feedback(ctx, "ย้าย HUD ไปที่ " + config.hudX + ", " + config.hudY);
										}))))
						.then(ClientCommands.literal("tax")
								.then(ClientCommands.argument("percent", DoubleArgumentType.doubleArg(0, 100)).executes(ctx -> {
									config.taxPercent = DoubleArgumentType.getDouble(ctx, "percent");
									config.save();
									return feedback(ctx, "ตั้งภาษีเงินที่ชนะเป็น " + config.taxPercent + "%");
								})))
						.then(ClientCommands.literal("debug").executes(ctx -> {
							config.debug = !config.debug;
							config.save();
							return feedback(ctx, "Debug: " + (config.debug ? "เปิด — ข้อความแชททั้งหมดจะถูกบันทึกที่ config/cfstats/debug.log และข้อความที่เข้าข่าย /cf จะโชว์ในแชท" : "ปิด"));
						}))
						.then(ClientCommands.literal("reload").executes(ctx -> {
							config = CfConfig.load();
							parser = new MessageParser(config);
							parser.compile(playerName());
							if (!parser.errors.isEmpty()) {
								for (String err : parser.errors) ctx.getSource().sendError(Component.literal("regex ผิด: " + err));
							}
							return feedback(ctx, "โหลด config ใหม่แล้ว");
						}))
						.then(ClientCommands.literal("reset")
								.executes(ctx -> feedback(ctx, "พิมพ์ /cfstats reset confirm เพื่อล้างสถิติทั้งหมด (ย้อนกลับไม่ได้)"))
								.then(ClientCommands.literal("confirm").executes(ctx -> {
									stats = new CfStats();
									stats.save();
									return feedback(ctx, "ล้างสถิติแล้ว");
								})))
						.then(ClientCommands.literal("help").executes(CfStatsClient::cmdHelp))
		));

		LOGGER.info("[CF Stats] พร้อมใช้งาน");
	}

	// ------------------------------------------------------------------ messages

	private static String playerName() {
		try {
			return Minecraft.getInstance().getUser().getName();
		} catch (Exception e) {
			return "";
		}
	}

	private static void onMessage(Component message, String channel) {
		String text = MessageParser.clean(message.getString());
		if (text.isEmpty()) return;

		if (config.debug) writeDebug(channel, text);
		if (!parser.isCoinflipMessage(text)) return;

		if (config.debug) {
			Minecraft mc = Minecraft.getInstance();
			if (mc.gui != null) mc.gui.hud.getChat().addClientSystemMessage(Component.literal("§8[CF debug] §7" + text));
		}

		parser.compile(playerName());
		long now = System.currentTimeMillis();
		Boolean side = parser.parseSide(text);
		MessageParser.Result result = parser.parseOutcome(text);

		if (result != null) {
			if (result.outcome() == MessageParser.Outcome.WIN) {
				double net = result.amount() * (1 - config.taxPercent / 100.0);
				stats.recordWin(result.amount(), net);
			} else {
				stats.recordLoss(result.amount());
			}

			if (side == null && pendingSide != null && now - pendingSideAt <= PAIR_WINDOW_MS) side = pendingSide;
			pendingSide = null;

			if (side != null) {
				stats.recordSide(side);
				flipAwaitingSideAt = 0;
			} else {
				flipAwaitingSideAt = now; // รอข้อความหัว/ก้อยที่อาจตามมา
			}
			stats.save();
		} else if (side != null) {
			if (flipAwaitingSideAt != 0 && now - flipAwaitingSideAt <= PAIR_WINDOW_MS) {
				stats.recordSide(side);
				flipAwaitingSideAt = 0;
				stats.save();
			} else {
				pendingSide = side;
				pendingSideAt = now;
			}
		}
	}

	private static void writeDebug(String channel, String text) {
		try {
			Files.createDirectories(CfConfig.debugLog().getParent());
			Files.writeString(CfConfig.debugLog(),
					LocalDateTime.now().withNano(0) + " [" + channel + "] " + text + System.lineSeparator(),
					StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		} catch (Exception e) {
			LOGGER.warn("[CF Stats] เขียน debug.log ไม่ได้", e);
		}
	}

	// ------------------------------------------------------------------ text

	private static String pct(long part, long total) {
		if (total == 0) return "-";
		return String.format(Locale.ROOT, "%.1f%%", part * 100.0 / total);
	}

	private static String signed(double v) {
		return (v > 0 ? "+" : "") + MessageParser.formatAmount(v);
	}

	private static String streakText() {
		if (stats.streak > 0) return "ชนะติด " + stats.streak;
		if (stats.streak < 0) return "แพ้ติด " + (-stats.streak);
		return "-";
	}

	private record Line(String text, int color) {}

	private static List<Line> lines() {
		long sides = stats.heads + stats.tails;
		List<Line> l = new ArrayList<>();
		l.add(new Line("CF Stats", COLOR_TITLE));
		l.add(new Line("หัว " + stats.heads + " (" + pct(stats.heads, sides) + ")  ก้อย " + stats.tails + " (" + pct(stats.tails, sides) + ")", COLOR_TEXT));
		l.add(new Line("ชนะ " + stats.wins + "  แพ้ " + stats.losses + "  อัตราชนะ " + pct(stats.wins, stats.flips()), COLOR_TEXT));
		l.add(new Line("กำไรสะสม " + signed(stats.profit), stats.profit > 0 ? COLOR_GREEN : stats.profit < 0 ? COLOR_RED : COLOR_TEXT));
		l.add(new Line("เดิมพันสูงสุด " + MessageParser.formatAmount(stats.biggestBet), COLOR_TEXT));
		l.add(new Line("สตรีค " + streakText(), stats.streak > 0 ? COLOR_GREEN : stats.streak < 0 ? COLOR_RED : COLOR_GRAY));
		return l;
	}

	// ------------------------------------------------------------------ HUD

	private static void renderHud(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		if (config == null || !config.hudEnabled) return;
		Minecraft mc = Minecraft.getInstance();

		Font font = mc.font;
		List<Line> lines = lines();
		int width = 0;
		for (Line line : lines) width = Math.max(width, font.width(line.text()));
		int lineH = 10;
		int x = config.hudX;
		int y = config.hudY;

		graphics.fill(x - 2, y - 2, x + width + 2, y + lines.size() * lineH, COLOR_BG);
		for (int i = 0; i < lines.size(); i++) {
			graphics.text(font, lines.get(i).text(), x, y + i * lineH, lines.get(i).color());
		}
	}

	// ------------------------------------------------------------------ commands

	private static int feedback(CommandContext<FabricClientCommandSource> ctx, String msg) {
		ctx.getSource().sendFeedback(Component.literal("§6[CF Stats] §f" + msg));
		return 1;
	}

	private static int cmdShow(CommandContext<FabricClientCommandSource> ctx) {
		for (Line line : lines()) ctx.getSource().sendFeedback(Component.literal(line.text()).withColor(line.color() & 0xFFFFFF));
		ctx.getSource().sendFeedback(Component.literal(
				"ชนะมากสุดตาเดียว " + MessageParser.formatAmount(stats.biggestWin)
						+ "  แพ้มากสุดตาเดียว " + MessageParser.formatAmount(stats.biggestLoss)
						+ "  ชนะติดสูงสุด " + stats.bestWinStreak
						+ "  แพ้ติดสูงสุด " + stats.worstLoseStreak).withColor(COLOR_GRAY & 0xFFFFFF));
		return 1;
	}

	private static int cmdHelp(CommandContext<FabricClientCommandSource> ctx) {
		String[] help = {
				"/cfstats — ดูสถิติในแชท",
				"/cfstats hud — เปิด/ปิด HUD",
				"/cfstats pos <x> <y> — ย้าย HUD",
				"/cfstats tax <เปอร์เซ็นต์> — ภาษีที่เซิร์ฟหักจากเงินที่ชนะ",
				"/cfstats debug — บันทึกข้อความแชทเพื่อตั้งค่ารูปแบบข้อความ",
				"/cfstats reload — โหลด config.json ใหม่",
				"/cfstats reset confirm — ล้างสถิติ",
		};
		for (String h : help) ctx.getSource().sendFeedback(Component.literal(h));
		return 1;
	}
}
