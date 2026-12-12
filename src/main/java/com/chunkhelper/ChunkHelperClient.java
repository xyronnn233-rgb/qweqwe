package com.chunkhelper;

import java.io.*;
import java.util.*;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import org.lwjgl.glfw.GLFW;

public class ChunkHelperClient implements ClientModInitializer {

    public static boolean enabled = false;
    public static String prefix = "wws";
    public static int counter = 1;
    public static int expandUp = 260;
    public static int expandDown = 260;
    public static boolean useCoords = true; // true: //pos1 x,y,z ; false: //pos1 от позиции игрока
    public static String teammates = ""; // ники через запятую
    public static int delayTicks = 5; // пауза между командами (20 тиков = 1 сек)

    private static boolean f10Was = false;
    private static final Set<String> done = new HashSet<>();
    private static final Deque<String> queue = new ArrayDeque<>();
    private static final Deque<int[]> pending = new ArrayDeque<>(); // чанки, ждущие привата
    private static int tick = 0;
    private static File cfgFile;

    @Override
    public void onInitializeClient() {
        cfgFile = new File(FabricLoader.getInstance().getConfigDir().toFile(), "chunkhelper.properties");
        load();

        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            queue.clear();
            pending.clear();
            done.clear();
        });
    }

    private void onTick(MinecraftClient mc) {
        if (mc.player == null || mc.world == null) return;

        // F10 зашита в коде (в настройках управления её нет)
        boolean f10 = GLFW.glfwGetKey(mc.getWindow().getHandle(), GLFW.GLFW_KEY_F10) == GLFW.GLFW_PRESS;
        if (f10 && !f10Was) {
            if (mc.currentScreen == null) mc.setScreen(new ChunkHelperScreen());
            else if (mc.currentScreen instanceof ChunkHelperScreen) mc.setScreen(null);
        }
        f10Was = f10;

        if (enabled) {
            int px = (int) Math.floor(mc.player.getX());
            int py = (int) Math.floor(mc.player.getY());
            int pz = (int) Math.floor(mc.player.getZ());
            int cx = px >> 4, cz = pz >> 4;
            String key = mc.world.getRegistryKey().getValue() + ":" + cx + ":" + cz;
            if (useCoords) {
                // по координатам: каждый новый чанк по пути запоминается в очередь, ничего не пропускается
                if (!done.contains(key)) {
                    done.add(key);
                    pending.add(new int[]{cx, cz, py});
                }
                if (queue.isEmpty() && !pending.isEmpty()) {
                    int[] c = pending.poll();
                    enqueueClaim(c[0] * 16, c[2], c[1] * 16);
                }
            } else if (queue.isEmpty() && !done.contains(key)) {
                // от позиции игрока: нужно стоять в чанке, пока идут команды
                done.add(key);
                enqueueClaim(px, py, pz);
            }
        }

        if (!queue.isEmpty() && ++tick >= delayTicks) {
            tick = 0;
            // то же самое, что набрать команду в чате: "/pos1 .." даёт //pos1, "rg claim .." даёт /rg claim
            mc.player.networkHandler.sendChatCommand(queue.poll());
        }
    }

    /** Приват чанка, в котором стоишь, прямо сейчас (кнопка в панели). */
    public static void claimNow() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null) return;
        int cx = ((int) Math.floor(mc.player.getX())) >> 4;
        int cz = ((int) Math.floor(mc.player.getZ())) >> 4;
        done.add(mc.world.getRegistryKey().getValue() + ":" + cx + ":" + cz);
        enqueueClaim((int) Math.floor(mc.player.getX()), (int) Math.floor(mc.player.getY()), (int) Math.floor(mc.player.getZ()));
    }

    private static void enqueueClaim(int px, int py, int pz) {
        if (useCoords) {
            // способ 1: точки по координатам углов чанка
            int x1 = (px >> 4) * 16, z1 = (pz >> 4) * 16, x2 = x1 + 15, z2 = z1 + 15;
            queue.add("/pos1 " + x1 + "," + py + "," + z1);      // //pos1 x,y,z
            queue.add("/pos2 " + x2 + "," + py + "," + z2);      // //pos2 x,y,z
        } else {
            // способ 2: //pos1 и //pos2 берут точку, где стоит игрок, потом расширяем до границ чанка
            int ox = Math.floorMod(px, 16), oz = Math.floorMod(pz, 16);
            queue.add("/pos1");
            queue.add("/pos2");
            if (ox > 0) queue.add("/expand " + ox + " west");
            if (15 - ox > 0) queue.add("/expand " + (15 - ox) + " east");
            if (oz > 0) queue.add("/expand " + oz + " north");
            if (15 - oz > 0) queue.add("/expand " + (15 - oz) + " south");
        }
        queue.add("/expand " + expandUp + " up");               // //expand 260 up
        queue.add("/expand " + expandDown + " down");           // //expand 260 down
        String name = prefix + counter;
        queue.add("rg claim " + name);                          // /rg claim wwsN
        for (String nick : teammates.split("[,\\s]+")) {
            if (nick.matches("[A-Za-z0-9_]{1,16}")) {
                queue.add("rg addmember " + name + " " + nick); // /rg addmember wwsN ник
            }
        }
        counter++;
        save();
    }

    public static void clearDone() { done.clear(); pending.clear(); }

    public static void load() {
        try (FileInputStream in = new FileInputStream(cfgFile)) {
            Properties p = new Properties();
            p.load(in);
            prefix = p.getProperty("prefix", prefix);
            counter = Integer.parseInt(p.getProperty("counter", "" + counter));
            expandUp = Integer.parseInt(p.getProperty("up", "" + expandUp));
            expandDown = Integer.parseInt(p.getProperty("down", "" + expandDown));
            useCoords = Boolean.parseBoolean(p.getProperty("useCoords", "" + useCoords));
            teammates = p.getProperty("teammates", teammates);
            delayTicks = Integer.parseInt(p.getProperty("delay", "" + delayTicks));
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
            p.setProperty("teammates", teammates);
            p.setProperty("delay", "" + delayTicks);
            p.store(out, "ChunkHelper");
        } catch (Exception ignored) {}
    }
}
