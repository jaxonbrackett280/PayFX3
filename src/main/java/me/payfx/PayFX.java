package me.payfx;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayDeque;
import java.util.Locale;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class PayFX implements ClientModInitializer {
    // The whole line must match, so normal player chat can't trigger it
    private static final String NAME = "(\\.?[A-Za-z0-9_]{1,16})";
    private static final String MONEY = "\\$\\s*([0-9][0-9,]*(?:\\.[0-9]+)?)\\s*([KMBT]?)";
    private static final Pattern PAID = Pattern.compile(
            "^" + NAME + " (?:has )?paid you " + MONEY + "\\.?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern WERE_PAID = Pattern.compile(
            "^You were paid " + MONEY + " by " + NAME + "\\.?$", Pattern.CASE_INSENSITIVE);
    private String lastLine = "";
    private boolean lastOverlay;
    private long lastTime;
    private static final String[] TITLES = {"PAYMENT", "NICE!", "MONEY RAIN", "HUGE!", "BILLIONAIRE", "INSANE!!", "GODLIKE!!!"};
    private static final int[] MILLIS = {3000, 4000, 5000, 6000, 7500, 9000, 11000};
    private static final int[] COLORS = {0xFFD23F, 0x55FF7A, 0x3FE0FF, 0xC653FF, 0xFF4FA3};

    private record Payment(String name, String amount, int tier) {}

    private final ArrayDeque<Payment> queue = new ArrayDeque<>();
    private Payment current;
    private long start;

    @Override
    public void onInitializeClient() {
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            String line = message.getString().replaceAll("\u00a7.", "").replace('\u00a0', ' ').trim();
            long now = System.currentTimeMillis();
            // The server can show one payment both in chat and above the hotbar
            if (line.equals(lastLine) && overlay != lastOverlay && now - lastTime < 1000) return;
            lastLine = line;
            lastOverlay = overlay;
            lastTime = now;
            read(line);
        });
        // "!testpay 5B" previews a payment and is never sent to the server
        ClientSendMessageEvents.ALLOW_CHAT.register(text -> {
            if (!text.startsWith("!testpay ")) return true;
            read("Test paid you $" + text.substring(9).trim());
            return false;
        });
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("payfx", "overlay"),
                (graphics, delta) -> render(graphics));
    }

    private void read(String line) {
        String name, number, unit;
        Matcher m = PAID.matcher(line);
        if (m.matches()) {
            name = m.group(1); number = m.group(2); unit = m.group(3);
        } else {
            m = WERE_PAID.matcher(line);
            if (!m.matches()) return;
            number = m.group(1); unit = m.group(2); name = m.group(3);
        }
        unit = unit.toUpperCase(Locale.ROOT);
        double value = Double.parseDouble(number.replace(",", ""));
        value *= switch (unit) { case "K" -> 1e3; case "M" -> 1e6; case "B" -> 1e9; case "T" -> 1e12; default -> 1; };
        double[] limits = {1e6, 1e7, 1e8, 1e9, 1e10, 1e11};
        int tier = 0;
        while (tier < limits.length && value >= limits[tier]) tier++;
        if (queue.size() < 10) queue.add(new Payment(name, "$" + number + unit, tier));
    }

    private static void sound(SoundEvent event, float pitch) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(event, pitch, 0.8f));
    }

    private void render(GuiGraphics g) {
        long now = System.currentTimeMillis();
        if (current != null && now - start > MILLIS[current.tier()]) current = null;
        if (current == null) {
            current = queue.poll();
            if (current == null) return;
            start = now;
            sound(SoundEvents.EXPERIENCE_ORB_PICKUP, 1f);
            if (current.tier() >= 1) sound(SoundEvents.PLAYER_LEVELUP, 1.2f);
            if (current.tier() >= 3) sound(SoundEvents.FIREWORK_ROCKET_BLAST, 1f);
            if (current.tier() >= 4) sound(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1f);
            if (current.tier() >= 5) sound(SoundEvents.LIGHTNING_BOLT_THUNDER, 1f);
            if (current.tier() >= 6) sound(SoundEvents.ENDER_DRAGON_GROWL, 1f);
        }

        int tier = current.tier();
        int w = g.guiWidth(), h = g.guiHeight();
        float t = (now - start) / 1000f;
        float left = (MILLIS[tier] - (now - start)) / 1000f;
        float fade = Math.max(0f, Math.min(1f, Math.min(t * 4, left)));
        int cx = w / 2, cy = h / 4;

        g.pose().pushMatrix();
        if (tier >= 4 && t < 1.5f) {   // screen shake
            float power = (tier - 3) * 3f * (1.5f - t);
            g.pose().translate((float) Math.sin(t * 90) * power, (float) Math.cos(t * 70) * power);
        }

        if (tier >= 4) g.fill(-20, -20, w + 20, h + 20, argb(0x14002A, 0.35f * fade));
        if (tier >= 6) {               // spinning rays
            for (int i = 0; i < 16; i++) {
                g.pose().pushMatrix();
                g.pose().translate(cx, cy);
                g.pose().rotate(t * 0.8f + i * 0.3927f);
                g.fill(0, -3, w, 3, argb(COLORS[i % COLORS.length], 0.28f * fade));
                g.pose().popMatrix();
            }
        }
        if (tier >= 1) confetti(g, w, h, t, fade, 60 + tier * 40);
        if (tier >= 2) moneyRain(g, w, h, t, 15 + tier * 12);
        if (tier >= 3) fireworks(g, w, h, t, fade, tier);
        if (tier >= 4) for (int i = 0; i < 3; i++) ring(g, cx, cy, ((t + i * 0.33f) % 1f) * w * 0.6f, COLORS[(i + tier) % 5], fade);
        if (tier >= 5) {
            vortex(g, cx, cy, t, fade);
            lightning(g, w, h, t, fade);
        }
        banner(g, cx, cy, t, fade, tier);
        g.pose().popMatrix();
    }

    private void banner(GuiGraphics g, int cx, int cy, float t, float fade, int tier) {
        Font font = Minecraft.getInstance().font;
        float pop = t < 0.3f ? t / 0.3f * 1.25f : Math.max(1f, 1.25f - (t - 0.3f));
        float scale = (1f + tier * 0.22f) * pop + (tier >= 3 ? (float) Math.sin(t * 8) * 0.06f : 0f);
        int color = tier >= 4 ? COLORS[(int) (t * 6) % 5] : COLORS[tier % 5];
        g.pose().pushMatrix();
        g.pose().translate(cx, cy);
        g.pose().scale(scale, scale);
        int half = Math.max(font.width(TITLES[tier]), font.width(current.name() + " paid you")) / 2 + 12;
        g.fill(-half, -20, half, 26, argb(0x0D0916, 0.75f * fade));
        g.fill(-half, -20, half, -18, argb(color, fade));
        g.fill(-half, 24, half, 26, argb(color, fade));
        if (fade > 0.1f) {
            g.drawCenteredString(font, TITLES[tier], 0, -14, argb(color, fade));
            g.drawCenteredString(font, current.name() + " paid you", 0, -2, argb(0xFFFFFF, fade));
            g.drawCenteredString(font, current.amount(), 0, 12, argb(0x55FF7A, fade));
        }
        g.pose().popMatrix();
    }

    private void confetti(GuiGraphics g, int w, int h, float t, float fade, int count) {
        Random r = new Random(7);
        for (int i = 0; i < count; i++) {
            float x = r.nextFloat() * w + (float) Math.sin(t * 3 + i) * 8;
            float speed = 40 + r.nextFloat() * 90;
            float y = (r.nextFloat() * h + t * speed) % h;
            int size = 2 + r.nextInt(3);
            g.fill((int) x, (int) y, (int) x + size, (int) y + size, argb(COLORS[i % 5], fade));
        }
    }

    private void moneyRain(GuiGraphics g, int w, int h, float t, int count) {
        ItemStack[] items = {new ItemStack(Items.EMERALD), new ItemStack(Items.GOLD_INGOT), new ItemStack(Items.DIAMOND)};
        Random r = new Random(21);
        for (int i = 0; i < count; i++) {
            int x = r.nextInt(Math.max(1, w - 16));
            float speed = 60 + r.nextFloat() * 100;
            float y = t * speed - r.nextFloat() * h;   // each one starts above the screen
            if (y > -16 && y < h) g.renderItem(items[i % items.length], x, (int) y);
        }
    }

    private void fireworks(GuiGraphics g, int w, int h, float t, float fade, int tier) {
        for (int burst = 0; burst < tier * 2; burst++) {
            float age = t - burst * 0.35f;
            if (age < 0) continue;
            float phase = age % 1.6f;
            Random r = new Random(burst * 31L + (int) (age / 1.6f) * 977L);
            float x = w * (0.1f + r.nextFloat() * 0.8f), y = h * (0.1f + r.nextFloat() * 0.6f);
            for (int i = 0; i < 36; i++) {
                double angle = i * Math.PI / 18;
                float dist = phase * (50 + r.nextFloat() * 30);
                int px = (int) (x + Math.cos(angle) * dist);
                int py = (int) (y + Math.sin(angle) * dist + phase * phase * 25);
                g.fill(px, py, px + 3, py + 3, argb(COLORS[burst % 5], fade * (1 - phase / 1.6f)));
            }
        }
    }

    private void ring(GuiGraphics g, int cx, int cy, float radius, int color, float fade) {
        for (int i = 0; i < 120; i++) {
            double angle = i * Math.PI / 60;
            int x = (int) (cx + Math.cos(angle) * radius), y = (int) (cy + Math.sin(angle) * radius * 0.6);
            g.fill(x, y, x + 3, y + 3, argb(color, fade * 0.8f));
        }
    }

    private void vortex(GuiGraphics g, int cx, int cy, float t, float fade) {
        for (int i = 0; i < 240; i++) {
            float dist = (i * 1.3f + t * 60) % 300;
            double angle = i * 0.25 + t * 2.5;
            int x = (int) (cx + Math.cos(angle) * dist), y = (int) (cy + Math.sin(angle) * dist);
            g.fill(x, y, x + 2, y + 2, argb(COLORS[i % 5], fade));
        }
    }

    private void lightning(GuiGraphics g, int w, int h, float t, float fade) {
        if (t % 1.2f > 0.25f) return;
        Random r = new Random((long) (t / 1.2f) + 5);
        for (int bolt = 0; bolt < 3; bolt++) {
            int x = r.nextInt(Math.max(1, w));
            for (int y = 0; y < h; y += 8) {
                int next = x + r.nextInt(17) - 8;
                g.fill(Math.min(x, next), y, Math.max(x, next) + 3, y + 3, argb(0xE8F8FF, fade));
                g.fill(next, y, next + 3, y + 8, argb(0xE8F8FF, fade));
                x = next;
            }
        }
    }

    private static int argb(int rgb, float alpha) {
        return ((int) (Math.max(0f, Math.min(1f, alpha)) * 255) << 24) | rgb;
    }
}
