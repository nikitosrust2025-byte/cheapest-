package com.example.cheapest;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class CheapestHighlight implements ClientModInitializer {

    // false = самый дешёвый лот по общей цене, true = самая низкая цена за 1 штуку
    static boolean perItem = false;

    // Ищет строку вида "Цена: $1,499,999" / "Стоимость: 1.5к" / "Price: 1,234"
    // UNICODE_CASE нужен, чтобы "Цена" с заглавной буквы находилась по слову "цена"
    static final Pattern PRICE_LINE = Pattern.compile(
            "(цена|стоимость|price)[^0-9]*([0-9][0-9.,\\s_']*)\\s*([кkмm]{0,3})",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    // Индекс самого дешёвого слота на текущей странице (-1 если нет)
    private static int bestIndex = -1;
    // Цена этого слота (с учётом режима)
    private static double bestValue = -1;
    // Экран, для которого уже подключена отрисовка (чтобы не рисовать дважды при ресайзе)
    private static Object drawnFor = null;

    @Override
    public void onInitializeClient() {
        ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
            if (!(screen instanceof GenericContainerScreen gcs)) return;

            GenericContainerScreenHandler handler = gcs.getScreenHandler();
            int rows = handler.getRows();
            int left = (gcs.width - 176) / 2;
            int top = (gcs.height - (114 + rows * 18)) / 2;

            // Кнопка под меню аукциона
            ButtonWidget buy = ButtonWidget.builder(
                            Text.literal("Купить дешёвый"),
                            b -> buyCheapest(gcs))
                    .dimensions(left, top + 114 + rows * 18 + 4, 118, 20)
                    .build();
            Screens.getButtons(screen).add(buy);

            // Кнопка "Обновить" рядом: нажимает первую кнопку нижнего ряда меню
            ButtonWidget refresh = ButtonWidget.builder(
                            Text.literal("Обновить"),
                            b -> clickSlot(gcs, (rows - 1) * 9))
                    .dimensions(left + 122, top + 114 + rows * 18 + 4, 54, 20)
                    .build();
            Screens.getButtons(screen).add(refresh);

            // Кнопка переключения режима: цена лота / цена за штуку
            ButtonWidget mode = ButtonWidget.builder(
                            modeText(),
                            b -> {
                                perItem = !perItem;
                                b.setMessage(modeText());
                            })
                    .dimensions(left, top + 114 + rows * 18 + 28, 176, 20)
                    .build();
            Screens.getButtons(screen).add(mode);

            if (drawnFor != screen) {
                drawnFor = screen;
                ScreenEvents.afterRender(screen).register((s, ctx, mx, my, delta) -> draw(gcs, ctx));
            }
        });
    }

    private static Text modeText() {
        return Text.literal(perItem ? "Режим: за 1 шт." : "Режим: за весь лот");
    }

    private static void findBest(GenericContainerScreenHandler handler) {
        int rows = handler.getRows();
        bestIndex = -1;
        bestValue = -1;
        double bestPrice = Double.MAX_VALUE;

        // Нижний ряд занят кнопками меню (обновить, мои лоты, страницы), его пропускаем
        for (int i = 0; i < (rows - 1) * 9; i++) {
            ItemStack stack = handler.slots.get(i).getStack();
            if (stack.isEmpty()) continue;

            double p = price(stack);
            if (p < 0) continue;
            if (perItem) p /= Math.max(1, stack.getCount());

            if (p < bestPrice) {
                bestPrice = p;
                bestValue = p;
                bestIndex = i;
            }
        }
    }

    private static void draw(GenericContainerScreen gcs, DrawContext ctx) {
        GenericContainerScreenHandler handler = gcs.getScreenHandler();
        findBest(handler);

        int rows = handler.getRows();
        int left = (gcs.width - 176) / 2;
        int top = (gcs.height - (114 + rows * 18)) / 2;

        // Строка состояния над окном аукциона: видно, нашёл ли мод цены
        MinecraftClient mc = MinecraftClient.getInstance();
        String label = bestIndex < 0
                ? "Цены в описании не найдены"
                : "Самый дешёвый: " + String.format(java.util.Locale.US, "%,.0f", bestValue).replace(',', ' ')
                        + (perItem ? " за 1 шт." : "");
        ctx.drawTextWithShadow(mc.textRenderer, label, left, Math.max(2, top - 12),
                bestIndex < 0 ? 0xFFFF5555 : 0xFF55FF55);
        if (bestIndex < 0) return;

        Slot best = handler.slots.get(bestIndex);
        int x = left + best.x;
        int y = top + best.y;

        // Тёмно-зелёный слот с яркой зелёной рамкой в 2 пикселя, предмет рисуем поверх
        int green = 0xFF22FF22;
        ctx.fill(x, y, x + 16, y + 16, 0xFF1F3B1F);
        ctx.fill(x - 1, y - 2, x + 17, y, green);          // верх
        ctx.fill(x - 1, y + 16, x + 17, y + 18, green);    // низ
        ctx.fill(x - 2, y - 1, x, y + 17, green);          // лево
        ctx.fill(x + 16, y - 1, x + 18, y + 17, green);    // право
        ItemStack stack = best.getStack();
        ctx.drawItem(stack, x, y);
        ctx.drawStackOverlay(mc.textRenderer, stack, x, y);
    }

    // Один клик по самому дешёвому лоту (как если бы ты нажал на него сам)
    private static void buyCheapest(GenericContainerScreen gcs) {
        GenericContainerScreenHandler handler = gcs.getScreenHandler();
        findBest(handler);
        if (bestIndex < 0) return;

        clickSlot(gcs, bestIndex);
    }

    private static void clickSlot(GenericContainerScreen gcs, int index) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.interactionManager == null || mc.player == null) return;

        mc.interactionManager.clickSlot(
                gcs.getScreenHandler().syncId, index, 0, SlotActionType.PICKUP, mc.player);
    }

    private static double price(ItemStack stack) {
        LoreComponent lore = stack.get(DataComponentTypes.LORE);
        if (lore == null) return -1;

        for (Text line : lore.lines()) {
            Matcher m = PRICE_LINE.matcher(line.getString());
            if (m.find()) {
                double v = parse(m.group(2), m.group(3).toLowerCase());
                if (v >= 0) return v;
            }
        }
        return -1;
    }

    private static double parse(String num, String suffix) {
        try {
            num = num.replaceAll("[\\s_']", "").replaceAll("[.,]+$", "");

            double mult = 1;
            if (!suffix.isEmpty()) {
                mult = (suffix.contains("м") || suffix.contains("m") || suffix.length() >= 2)
                        ? 1_000_000 : 1_000;
            }

            if (mult > 1 && num.matches("\\d+[.,]\\d{1,2}")) {
                num = num.replace(',', '.');
            } else {
                num = num.replaceAll("[.,]", "");
            }
            return Double.parseDouble(num) * mult;
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
