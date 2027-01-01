package com.autobuy;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.item.Items;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Properties;

public class AutoBuy implements ClientModInitializer {
    private static final int DELAY = 10;     // ticks between actions (20 = 1 second)
    private static final int TIMEOUT = 100;  // give up after 5 seconds

    private enum Step { IDLE, CATEGORY, BONE, AMOUNT, BUY }

    private Step step = Step.IDLE;
    private int wait;
    private int age;
    private String command = "shop";

    @Override
    public void onInitializeClient() {
        KeyBinding.Category category = KeyBinding.Category.create(Identifier.of("autobuy", "main"));
        KeyBinding key = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.autobuy.buy", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_B, category));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (key.wasPressed()) {
                if (step == Step.IDLE) start(client);
            }
            tick(client);
        });
    }

    private void start(MinecraftClient client) {
        if (client.player == null) return;
        loadConfig();
        client.player.networkHandler.sendChatCommand(command);
        next(Step.CATEGORY);
    }

    private void next(Step newStep) {
        step = newStep;
        wait = DELAY;
        age = 0;
    }

    private void tick(MinecraftClient client) {
        if (step == Step.IDLE) return;
        if (client.player == null || client.interactionManager == null) {
            step = Step.IDLE;
            return;
        }
        age++;
        if (wait > 0) {
            wait--;
            return;
        }
        if (client.currentScreen instanceof HandledScreen<?> screen) {
            ScreenHandler handler = screen.getScreenHandler();
            Slot slot = find(client, handler);
            if (slot != null) {
                client.interactionManager.clickSlot(handler.syncId, slot.id, 0, SlotActionType.PICKUP, client.player);
                switch (step) {
                    case CATEGORY -> next(Step.BONE);
                    case BONE -> next(Step.AMOUNT);
                    case AMOUNT -> next(Step.BUY);
                    default -> step = Step.IDLE;
                }
                return;
            }
        }
        if (age > TIMEOUT) {
            say(client, "AutoBuy stopped, could not find: " + step);
            listButtons(client);
            step = Step.IDLE;
        }
    }

    // Finds the button for the current step. Never looks at your own inventory.
    private Slot find(MinecraftClient client, ScreenHandler handler) {
        for (Slot slot : handler.slots) {
            if (slot.inventory == client.player.getInventory() || slot.getStack().isEmpty()) continue;
            String name = clean(slot.getStack().getName().getString());
            boolean bone = slot.getStack().isOf(Items.BONE);
            boolean match = switch (step) {
                case CATEGORY -> name.contains("mob drop");
                case BONE -> bone;
                case AMOUNT -> name.contains("64") && !name.contains("remove")
                        && !name.contains("sell") && !name.contains("-");
                case BUY -> !bone && (name.contains("confirm") || name.equals("buy"));
                default -> false;
            };
            if (match) return slot;
        }
        return null;
    }

    // Lowercase, without color codes and small-caps fonts
    private static String clean(String text) {
        String small = "\u1d00\u0299\u1d04\u1d05\u1d07\ua730\u0262\u029c\u026a\u1d0a\u1d0b\u029f\u1d0d\u0274\u1d0f\u1d18\u0280\ua731\u1d1b\u1d1c\u1d20\u1d21\u028f\u1d22";
        String plain = "abcdefghijklmnoprstuvwyz";
        String result = text.replaceAll("\u00a7.", "");
        for (int i = 0; i < small.length(); i++) result = result.replace(small.charAt(i), plain.charAt(i));
        return result.toLowerCase(Locale.ROOT).trim();
    }

    private void say(MinecraftClient client, String message) {
        client.player.sendMessage(Text.literal(message), false);
    }

    // Helps fix the mod: shows the button names of the menu that is open
    private void listButtons(MinecraftClient client) {
        if (!(client.currentScreen instanceof HandledScreen<?> screen)) {
            say(client, "No menu is open");
            return;
        }
        StringBuilder names = new StringBuilder("Buttons:");
        for (Slot slot : screen.getScreenHandler().slots) {
            if (slot.inventory != client.player.getInventory() && !slot.getStack().isEmpty()) {
                names.append(" [").append(slot.getStack().getName().getString()).append("]");
            }
        }
        say(client, names.toString());
    }

    // File: .minecraft/config/autobuy.properties (read on every key press)
    private void loadConfig() {
        Path path = FabricLoader.getInstance().getConfigDir().resolve("autobuy.properties");
        try {
            if (Files.notExists(path)) Files.writeString(path, "command=shop\n");
            Properties p = new Properties();
            try (Reader r = Files.newBufferedReader(path)) {
                p.load(r);
            }
            command = p.getProperty("command", "shop").trim().replaceFirst("^/", "");
        } catch (IOException e) {
            System.err.println("AutoBuy config error: " + e.getMessage());
        }
    }
}
