package com.chunkhelper;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

public class ChunkHelperScreen extends Screen {

    private TextFieldWidget prefixField, counterField, teamField;

    public ChunkHelperScreen() {
        super(Text.literal("Настройки автопривата"));
    }

    private Text methodLabel() {
        return Text.literal("Точки: " + (ChunkHelperClient.useCoords ? "по координатам" : "от позиции игрока"));
    }

    private Text label() {
        return Text.literal("Автоприват: " + (ChunkHelperClient.enabled ? "Да" : "Нет"));
    }

    @Override
    protected void init() {
        int cx = width / 2;
        int y = height / 2 - 70;

        addDrawableChild(ButtonWidget.builder(label(), b -> {
            applyFields();
            ChunkHelperClient.enabled = !ChunkHelperClient.enabled;
            b.setMessage(label());
        }).dimensions(cx - 100, y, 200, 20).build());

        prefixField = new TextFieldWidget(textRenderer, cx - 100, y + 40, 97, 20, Text.literal("Название"));
        prefixField.setText(ChunkHelperClient.prefix);
        addDrawableChild(prefixField);

        counterField = new TextFieldWidget(textRenderer, cx + 3, y + 40, 97, 20, Text.literal("Номер"));
        counterField.setText("" + ChunkHelperClient.counter);
        addDrawableChild(counterField);

        teamField = new TextFieldWidget(textRenderer, cx - 100, y + 74, 200, 20, Text.literal("Тиммейты"));
        teamField.setMaxLength(200);
        teamField.setText(ChunkHelperClient.teammates);
        addDrawableChild(teamField);

        addDrawableChild(ButtonWidget.builder(methodLabel(), b -> {
            ChunkHelperClient.useCoords = !ChunkHelperClient.useCoords;
            ChunkHelperClient.save();
            b.setMessage(methodLabel());
        }).dimensions(cx - 100, y + 100, 200, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("Заприватить этот чанк"), b -> {
            applyFields();
            ChunkHelperClient.claimNow();
        }).dimensions(cx - 100, y + 126, 200, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("Сбросить память чанков"), b ->
                ChunkHelperClient.clearDone()).dimensions(cx - 100, y + 152, 200, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("Готово"), b -> close())
                .dimensions(cx - 100, y + 184, 200, 20).build());
    }

    private void applyFields() {
        String p = prefixField.getText().trim();
        if (!p.isEmpty()) ChunkHelperClient.prefix = p;
        try { ChunkHelperClient.counter = Integer.parseInt(counterField.getText().trim()); }
        catch (NumberFormatException ignored) {}
        ChunkHelperClient.teammates = teamField.getText().trim();
        ChunkHelperClient.save();
    }

    @Override
    public void removed() { applyFields(); }

    @Override
    public boolean shouldPause() { return false; }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        int cx = width / 2, y = height / 2 - 70;
        ctx.drawCenteredTextWithShadow(textRenderer, title, cx, y - 22, 0xFFFFFFFF);
        ctx.drawTextWithShadow(textRenderer, Text.literal("Название"), cx - 100, y + 30, 0xFFAAAAAA);
        ctx.drawTextWithShadow(textRenderer, Text.literal("След. номер"), cx + 3, y + 30, 0xFFAAAAAA);
        ctx.drawTextWithShadow(textRenderer, Text.literal("Тиммейты (ники через запятую)"), cx - 100, y + 63, 0xFFAAAAAA);
        ctx.drawTextWithShadow(textRenderer, Text.literal("Бинд: F10"), 6, height - 14, 0xFFAAAAAA);
    }
}
