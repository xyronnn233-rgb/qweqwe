package com.chunkhelper;

import java.io.*;
import java.util.*;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.advancement.AdvancementsScreen;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

public class ChunkHelperClient implements ClientModInitializer {

    // ---- настройки (панель F10) ----
    public static boolean enabled = false;          // по умолчанию выключен
    public static String prefix = "wws";
    public static int counter = 1;
    public static boolean useCoords = true;         // true: //pos1 x,y,z ; false: //pos1 от позиции игрока
    public static boolean fullHeight = true;        // true: высота 0-255 сразу (меньше команд)
    public static int expandUp = 260;
    public static int expandDown = 260;
    public static String teammates = "";            // ники -> /rg addmember
    public static String owners = "";               // ники -> /rg addowner

    // ---- защита от кика за спам ----
    // Сервер: каждая команда/сообщение +20 очков, -1 за тик, кик при >200.
    // Считаем то же самое (включая твои собственные команды) и шлём, только пока очков <= 100.
    private static final float SPAM_LIMIT_TO_SEND = 100f;
    private static float spam = 0;
    private static boolean sendingOwn = false;
    private static int gap = 0;
    private static long now = 0;

    private static boolean comboWas = false;

    // ---- память ----
    private static final Map<String, String> done = new HashMap<>();   // ключ чанка -> имя региона (подтверждено сервером)
    private static final Set<String> tried = new HashSet<>();          // чанки, которые уже пробовали в этой сессии
    private static final Deque<int[]> pending = new ArrayDeque<>();    // чанки в очереди (cx, cz, y)
    private static final Deque<String> queue = new ArrayDeque<>();     // команды на отправку
    private static InFlight inFlight = null;
    private static int conflictRetries = 0;
    private static File cfgFile, memFile;

    private static class InFlight {
        String key, name;
        int cx, cz, py;
        long deadline = Long.MAX_VALUE; // выставляется, когда "rg claim" реально отправлен
    }

    @Override
    public void onInitializeClient() {
        File dir = FabricLoader.getInstance().getConfigDir().toFile();
        cfgFile = new File(dir, "chunkhelper.properties");
        memFile = new File(dir, "chunkhelper-chunks.txt");
        load();
        loadMem();

        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> resetSession());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> resetSession());

        ClientReceiveMessageEvents.GAME.register((message, overlay) -> onServerMessage(message.getString()));
        ClientSendMessageEvents.COMMAND.register(cmd -> { if (!sendingOwn) spam += 20; });
        ClientSendMessageEvents.CHAT.register(msg -> { if (!sendingOwn) spam += 20; });
    }

    private static void resetSession() {
        queue.clear();
        pending.clear();
        tried.clear();
        inFlight = null;
        spam = 0;
        gap = 0;
    }

    // ================= главный цикл =================
    private void onTick(MinecraftClient mc) {
        now++;
        spam = Math.max(0, spam - 0.9f);
        if (mc.player == null || mc.world == null) return;

        // Панель: одновременно 9 + L (зашито в коде, в настройках управления этого нет).
        // Ванильная L открывает достижения, поэтому в этом случае подменяем их нашей панелью.
        long w = mc.getWindow().getHandle();
        boolean combo = GLFW.glfwGetKey(w, GLFW.GLFW_KEY_9) == GLFW.GLFW_PRESS
                && GLFW.glfwGetKey(w, GLFW.GLFW_KEY_L) == GLFW.GLFW_PRESS;
        if (combo && !comboWas) {
            if (mc.currentScreen == null || mc.currentScreen instanceof AdvancementsScreen) {
                mc.setScreen(new ChunkHelperScreen());
            }
        }
        comboWas = combo;

        if (inFlight != null && now > inFlight.deadline) failClaim("сервер не ответил", false);

        int px = (int) Math.floor(mc.player.getX());
        int py = (int) Math.floor(mc.player.getY());
        int pz = (int) Math.floor(mc.player.getZ());
        boolean idle = queue.isEmpty() && inFlight == null;

        if (enabled) {
            int cx = px >> 4, cz = pz >> 4;
            String key = key(mc, cx, cz);
            if (useCoords) {
                // по координатам: каждый новый чанк по пути встаёт в очередь, ничего не пропускается
                if (!done.containsKey(key) && !tried.contains(key)) {
                    tried.add(key);
                    pending.add(new int[]{cx, cz, py});
                }
            } else if (idle && !done.containsKey(key) && !tried.contains(key)) {
                // от позиции игрока: нужно стоять в чанке, пока идут команды
                startClaim(mc, px, py, pz);
                idle = false;
            }
        }

        if (useCoords && idle && !pending.isEmpty()) {
            int[] c = pending.poll();
            startClaim(mc, c[0] * 16, c[2], c[1] * 16);
        }

        // отправка: только пока "очков спама" мало
        if (gap > 0) {
            gap--;
        } else if (!queue.isEmpty() && spam <= SPAM_LIMIT_TO_SEND) {
            String cmd = queue.poll();
            sendingOwn = true;
            try {
                mc.player.networkHandler.sendChatCommand(cmd);
            } finally {
                sendingOwn = false;
            }
            spam += 20;
            gap = 2;
            if (cmd.startsWith("rg claim ") && inFlight != null) inFlight.deadline = now + 140; // ждём ответ до 7 сек
        }
    }

    // ================= приват чанка =================
    private static void startClaim(MinecraftClient mc, int px, int py, int pz) {
        int cx = px >> 4, cz = pz >> 4;
        InFlight f = new InFlight();
        f.key = key(mc, cx, cz);
        f.cx = cx;
        f.cz = cz;
        f.py = py;
        f.name = prefix + counter;
        tried.add(f.key);
        inFlight = f;
        enqueueCommands(px, py, pz, f.name);
    }

    private static void enqueueCommands(int px, int py, int pz, String name) {
        if (useCoords) {
            int x1 = (px >> 4) * 16, z1 = (pz >> 4) * 16, x2 = x1 + 15, z2 = z1 + 15;
            int yA = fullHeight ? 0 : py, yB = fullHeight ? 255 : py;
            queue.add("/pos1 " + x1 + "," + yA + "," + z1);      // //pos1 x,y,z
            queue.add("/pos2 " + x2 + "," + yB + "," + z2);      // //pos2 x,y,z
        } else {
            // //pos1 и //pos2 берут точку, где стоит игрок, потом расширяем до границ чанка
            int ox = Math.floorMod(px, 16), oz = Math.floorMod(pz, 16);
            queue.add("/pos1");
            queue.add("/pos2");
            if (ox > 0) queue.add("/expand " + ox + " west");
            if (15 - ox > 0) queue.add("/expand " + (15 - ox) + " east");
            if (oz > 0) queue.add("/expand " + oz + " north");
            if (15 - oz > 0) queue.add("/expand " + (15 - oz) + " south");
        }
        if (useCoords && fullHeight) {
            // высота уже 0-255
        } else if (fullHeight) {
            queue.add("/expand vert");
        } else {
            queue.add("/expand " + expandUp + " up");
            queue.add("/expand " + expandDown + " down");
        }
        queue.add("rg claim " + name);

        List<String> ownerList = nicks(owners);
        for (String nick : ownerList) {
            queue.add("rg addowner " + name + " " + nick);
        }
        for (String nick : nicks(teammates)) {
            if (ownerList.stream().noneMatch(o -> o.equalsIgnoreCase(nick))) {
                queue.add("rg addmember " + name + " " + nick);
            }
        }
    }

    // ================= ответы сервера =================
    private static void onServerMessage(String msg) {
        InFlight f = inFlight;
        if (f == null) return;
        if (msg.contains("claimed named '" + f.name + "'")) {
            done.put(f.key, f.name);
            counter++;
            conflictRetries = 0;
            inFlight = null;
            save();
            saveMem();
            return;
        }
        if (f.deadline == Long.MAX_VALUE) return; // "rg claim" ещё не отправлен
        String low = msg.toLowerCase();
        if (low.contains("already exist")) failClaim("имя занято", true);
        else if (low.contains("overlap") || low.contains("permission") || low.contains("too many")) failClaim(msg, false);
    }

    private static void failClaim(String reason, boolean nameTaken) {
        InFlight f = inFlight;
        inFlight = null;
        queue.clear();
        if (f == null) return;
        if (nameTaken) {
            counter++;
            save();
            if (useCoords && conflictRetries < 10) {
                conflictRetries++;
                tried.remove(f.key);
                pending.addFirst(new int[]{f.cx, f.cz, f.py});
                return;
            }
        }
        say("чанк " + f.cx + ", " + f.cz + " не заприватился: " + reason);
    }

    private static void say(String text) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player != null) mc.player.sendMessage(Text.literal("[ChunkHelper] " + text), false);
    }

    // ================= для панели =================
    public static void claimNow() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null) return;
        int px = (int) Math.floor(mc.player.getX());
        int py = (int) Math.floor(mc.player.getY());
        int pz = (int) Math.floor(mc.player.getZ());
        String key = key(mc, px >> 4, pz >> 4);
        if (done.containsKey(key)) {
            say("этот чанк уже запривачен как " + done.get(key));
            return;
        }
        if (useCoords) {
            tried.add(key);
            pending.add(new int[]{px >> 4, pz >> 4, py});
        } else if (queue.isEmpty() && inFlight == null) {
            startClaim(mc, px, py, pz);
        }
    }

    /** Стереть память по текущему серверу. */
    public static void resetServerMemory() {
        MinecraftClient mc = MinecraftClient.getInstance();
        String prefixKey = serverId(mc) + "|";
        done.keySet().removeIf(k -> k.startsWith(prefixKey));
        tried.clear();
        pending.clear();
        saveMem();
    }

    public static String statusCurrent() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null) return "";
        int cx = ((int) Math.floor(mc.player.getX())) >> 4;
        int cz = ((int) Math.floor(mc.player.getZ())) >> 4;
        String key = key(mc, cx, cz);
        String where = "Чанк " + cx + ", " + cz + ": ";
        if (done.containsKey(key)) return where + "запривачен как " + done.get(key);
        if (inFlight != null && key.equals(inFlight.key)) return where + "приватится...";
        if (tried.contains(key)) return where + "в очереди или не удалось";
        return where + "мод его не помнит";
    }

    // ================= память и настройки =================
    private static String serverId(MinecraftClient mc) {
        ServerInfo e = mc.getCurrentServerEntry();
        return e != null ? e.address : "local";
    }

    private static String key(MinecraftClient mc, int cx, int cz) {
        return serverId(mc) + "|" + mc.world.getRegistryKey().getValue() + "|" + cx + "|" + cz;
    }

    private static List<String> nicks(String raw) {
        List<String> out = new ArrayList<>();
        for (String nick : raw.split("[,\\s]+")) {
            if (nick.matches("[A-Za-z0-9_]{1,16}") && out.stream().noneMatch(o -> o.equalsIgnoreCase(nick))) out.add(nick);
        }
        return out;
    }

    private static void loadMem() {
        done.clear();
        try (BufferedReader r = new BufferedReader(new FileReader(memFile))) {
            String line;
            while ((line = r.readLine()) != null) {
                int i = line.indexOf('\t');
                if (i > 0) done.put(line.substring(0, i), line.substring(i + 1));
            }
        } catch (Exception ignored) {}
    }

    private static void saveMem() {
        try (PrintWriter w = new PrintWriter(new FileWriter(memFile))) {
            for (Map.Entry<String, String> e : done.entrySet()) w.println(e.getKey() + "\t" + e.getValue());
        } catch (Exception ignored) {}
    }

    public static void load() {
        try (FileInputStream in = new FileInputStream(cfgFile)) {
            Properties p = new Properties();
            p.load(in);
            prefix = p.getProperty("prefix", prefix);
            counter = Integer.parseInt(p.getProperty("counter", "" + counter));
            expandUp = Integer.parseInt(p.getProperty("up", "" + expandUp));
            expandDown = Integer.parseInt(p.getProperty("down", "" + expandDown));
            useCoords = Boolean.parseBoolean(p.getProperty("useCoords", "" + useCoords));
            fullHeight = Boolean.parseBoolean(p.getProperty("fullHeight", "" + fullHeight));
            teammates = p.getProperty("teammates", teammates);
            owners = p.getProperty("owners", owners);
        } catch (Exception ignored) {}
    }

    public static void save() {
        try (FileOutputStream out = new FileOutputStream(cfgFile)) {
            Properties p = new Properties();
            p.setProperty("prefix", prefix);
            p.setProperty("counter", "" + counter);
            p.setProperty("up", "" + expandUp);
            p.setProperty("down", "" + expandDown);
            p.setProperty("useCoords", "" + useCoords);
            p.setProperty("fullHeight", "" + fullHeight);
            p.setProperty("teammates", teammates);
            p.setProperty("owners", owners);
            p.store(out, "ChunkHelper");
        } catch (Exception ignored) {}
    }
}
