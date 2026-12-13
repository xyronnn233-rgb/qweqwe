package com.chunkhelper;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

public class ChunkHelperScreen extends Screen {

    private TextFieldWidget prefixField, counterField, teamField, ownerField;

    public ChunkHelperScreen() {
        super(Text.literal("ChunkHelper"));
    }

    private Text label() {
        return Text.literal("Автоприват: " + (ChunkHelperClient.enabled ? "Да" : "Нет"));
    }

    private Text methodLabel() {
        return Text.literal("Точки: " + (ChunkHelperClient.useCoords ? "координаты" : "от игрока"));
    }

    @Override
    protected void init() {
        int cx = width / 2;
        int left = cx - 150;
        int y = height / 2 - 62;

        // ряд 1: два переключателя рядом
        addDrawableChild(ButtonWidget.builder(label(), b -> {
            applyFields();
            ChunkHelperClient.enabled = !ChunkHelperClient.enabled;
            b.setMessage(label());
        }).dimensions(left, y, 147, 20).build());

        addDrawableChild(ButtonWidget.builder(methodLabel(), b -> {
            ChunkHelperClient.useCoords = !ChunkHelperClient.useCoords;
            ChunkHelperClient.save();
            b.setMessage(methodLabel());
        }).dimensions(cx + 3, y, 147, 20).build());

        // ряд 2: название и номер
        prefixField = new TextFieldWidget(textRenderer, left + 62, y + 24, 88, 18, Text.literal("Название"));
        prefixField.setText(ChunkHelperClient.prefix);
        addDrawableChild(prefixField);

        counterField = new TextFieldWidget(textRenderer, cx + 20, y + 24, 130, 18, Text.literal("Номер"));
        counterField.setText("" + ChunkHelperClient.counter);
        addDrawableChild(counterField);

        // ряд 3: мемберы (rg addmember)
        teamField = new TextFieldWidget(textRenderer, left + 62, y + 46, 238, 18, Text.literal("Мемберы"));
        teamField.setMaxLength(200);
        teamField.setText(ChunkHelperClient.teammates);
        addDrawableChild(teamField);

        // ряд 4: овнеры (rg addowner)
        ownerField = new TextFieldWidget(textRenderer, left + 62, y + 68, 238, 18, Text.literal("Овнеры"));
        ownerField.setMaxLength(200);
        ownerField.setText(ChunkHelperClient.owners);
        addDrawableChild(ownerField);

        // ряд 5: действия
        addDrawableChild(ButtonWidget.builder(Text.literal("Заприватить чанк"), b -> {
            applyFields();
            ChunkHelperClient.claimNow();
        }).dimensions(left, y + 94, 300, 20).build());

        // ряд 6: сброс памяти сервера и готово
        addDrawableChild(ButtonWidget.builder(Text.literal("Сбросить память"), b ->
                ChunkHelperClient.resetServerMemory()).dimensions(left, y + 120, 147, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("Готово"), b -> close())
                .dimensions(cx + 3, y + 120, 147, 20).build());
    }

    private void applyFields() {
        String p = prefixField.getText().trim();
        if (!p.isEmpty()) ChunkHelperClient.prefix = p;
        try { ChunkHelperClient.counter = Integer.parseInt(counterField.getText().trim()); }
        catch (NumberFormatException ignored) {}
        ChunkHelperClient.teammates = teamField.getText().trim();
        ChunkHelperClient.owners = ownerField.getText().trim();
        ChunkHelperClient.save();
    }

    @Override
    public void removed() { applyFields(); }

    @Override
    public boolean shouldPause() { return false; }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        int cx = width / 2, left = cx - 150, y = height / 2 - 62;
        ctx.drawCenteredTextWithShadow(textRenderer, title, cx, y - 16, 0xFFFFFFFF);
        ctx.drawTextWithShadow(textRenderer, Text.literal("Название:"), left, y + 29, 0xFFAAAAAA);
        ctx.drawTextWithShadow(textRenderer, Text.literal("№"), cx + 8, y + 29, 0xFFAAAAAA);
        ctx.drawTextWithShadow(textRenderer, Text.literal("Мемберы:"), left, y + 51, 0xFFAAAAAA);
        ctx.drawTextWithShadow(textRenderer, Text.literal("Овнеры:"), left, y + 73, 0xFFAAAAAA);
        ctx.drawCenteredTextWithShadow(textRenderer, Text.literal(ChunkHelperClient.statusCurrent()), cx, y + 146, 0xFFFFFFAA);
        ctx.drawTextWithShadow(textRenderer, Text.literal("Бинд: - + ="), 6, height - 14, 0xFFAAAAAA);
    }
}
