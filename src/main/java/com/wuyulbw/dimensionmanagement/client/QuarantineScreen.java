package com.wuyulbw.dimensionmanagement.client;

import com.wuyulbw.dimensionmanagement.network.QuarantineActionPayload;
import com.wuyulbw.dimensionmanagement.network.QuarantineDataPayload;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

public final class QuarantineScreen extends Screen {
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter
            .ofPattern("MM-dd HH:mm")
            .withZone(ZoneId.systemDefault());
    private static final int ROW_HEIGHT = 46;
    private static final int BUTTON_WIDTH = 44;

    private final QuarantineDataPayload payload;
    private final HeaderAndFooterLayout layout;
    private EntryList list;

    public QuarantineScreen(QuarantineDataPayload payload) {
        super(Component.literal("暂存区"));
        this.payload = payload;
        this.layout = new HeaderAndFooterLayout(this);
    }

    @Override
    protected void init() {
        LinearLayout header = this.layout.addToHeader(LinearLayout.vertical().spacing(3));
        header.defaultCellSetting().alignHorizontallyCenter();
        header.addChild(new StringWidget(this.getTitle(), this.font));
        header.addChild(new StringWidget(
                320,
                9,
                Component.literal(this.payload.message().isEmpty() ? "管理员操作会写入审计日志" : this.payload.message()),
                this.font
        ));
        header.addChild(new StringWidget(
                320,
                9,
                Component.literal(
                        "共 " + this.payload.total() + " 条 | 第 "
                                + this.payload.page() + "/" + this.payload.pages() + " 页"
                ),
                this.font
        ));

        this.list = new EntryList();
        this.layout.addToContents(this.list);

        // 四个默认 150 宽的按钮加起来 624，窄窗口会出屏；按当前宽度平均分配，320 下每个 70
        int footerSpacing = 8;
        int footerMargin = 8;
        int footerButtonWidth = Math.min(
                150,
                Math.max(50, (this.width - footerMargin * 2 - footerSpacing * 3) / 4)
        );
        LinearLayout footer = this.layout.addToFooter(LinearLayout.horizontal().spacing(footerSpacing));
        Button refresh = footer.addChild(Button.builder(Component.literal("刷新"), button ->
                send("", QuarantineActionPayload.ACTION_REFRESH, this.payload.page())
        ).build());
        Button previous = footer.addChild(Button.builder(Component.literal("上一页"), button ->
                send("", QuarantineActionPayload.ACTION_REFRESH, this.payload.page() - 1)
        ).build());
        previous.active = this.payload.page() > 1;
        Button next = footer.addChild(Button.builder(Component.literal("下一页"), button ->
                send("", QuarantineActionPayload.ACTION_REFRESH, this.payload.page() + 1)
        ).build());
        next.active = this.payload.page() < this.payload.pages();
        Button close = footer.addChild(Button.builder(Component.literal("关闭"), button -> this.onClose()).build());
        refresh.setWidth(footerButtonWidth);
        previous.setWidth(footerButtonWidth);
        next.setWidth(footerButtonWidth);
        close.setWidth(footerButtonWidth);

        this.layout.visitWidgets(this::addRenderableWidget);
        this.repositionElements();
    }

    @Override
    protected void repositionElements() {
        this.layout.arrangeElements();
        if (this.list != null) {
            this.list.updateSize(this.width, this.layout);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void send(String entryId, int action, int page) {
        ClientPacketDistributor.sendToServer(new QuarantineActionPayload(entryId, action, page));
    }

    private static String formatTime(long epochMillis) {
        return TIME_FORMAT.format(Instant.ofEpochMilli(epochMillis));
    }

    private final class EntryList extends ContainerObjectSelectionList<EntryRow> {
        private EntryList() {
            super(
                    QuarantineScreen.this.minecraft,
                    QuarantineScreen.this.width,
                    QuarantineScreen.this.layout.getContentHeight(),
                    QuarantineScreen.this.layout.getHeaderHeight(),
                    ROW_HEIGHT
            );
            for (QuarantineDataPayload.Entry entry : QuarantineScreen.this.payload.entries()) {
                this.addEntry(new EntryRow(entry));
            }
        }
    }

    private final class EntryRow extends ContainerObjectSelectionList.Entry<EntryRow> {
        private final QuarantineDataPayload.Entry entry;
        private final Button returnButton;
        private final Button claimButton;
        private final Button destroyButton;

        private EntryRow(QuarantineDataPayload.Entry entry) {
            this.entry = entry;
            this.returnButton = Button.builder(
                    Component.literal("返还"),
                    button -> send(entry.id(), QuarantineActionPayload.ACTION_RETURN, payload.page())
            ).build();
            this.claimButton = Button.builder(
                    Component.literal("领取"),
                    button -> send(entry.id(), QuarantineActionPayload.ACTION_CLAIM, payload.page())
            ).build();
            this.destroyButton = Button.builder(
                    Component.literal("销毁"),
                    button -> send(entry.id(), QuarantineActionPayload.ACTION_DESTROY, payload.page())
            ).build();
            this.returnButton.setWidth(BUTTON_WIDTH);
            this.claimButton.setWidth(BUTTON_WIDTH);
            this.destroyButton.setWidth(BUTTON_WIDTH);
        }

        @Override
        public void extractContent(
                GuiGraphicsExtractor graphics,
                int mouseX,
                int mouseY,
                boolean hovered,
                float a
        ) {
            int x = this.getContentX() + 2;
            int y = this.getContentY() + 2;
            graphics.text(
                    QuarantineScreen.this.font,
                    Component.literal(this.entry.item() + " x" + this.entry.count()),
                    x,
                    y,
                    0xFFFFFF
            );
            graphics.text(
                    QuarantineScreen.this.font,
                    Component.literal(this.entry.owner() + " | " + this.entry.dimension()),
                    x,
                    y + 12,
                    0xA0A0A0
            );
            graphics.text(
                    QuarantineScreen.this.font,
                    Component.literal(this.entry.reason() + " | " + formatTime(this.entry.createdAt())),
                    x,
                    y + 24,
                    0x808080
            );

            int right = this.getContentRight();
            this.destroyButton.setX(right - BUTTON_WIDTH - 2);
            this.claimButton.setX(right - BUTTON_WIDTH * 2 - 6);
            this.returnButton.setX(right - BUTTON_WIDTH * 3 - 10);
            for (Button button : List.of(this.returnButton, this.claimButton, this.destroyButton)) {
                button.setY(this.getContentY() + 12);
                button.extractRenderState(graphics, mouseX, mouseY, a);
            }
        }

        @Override
        public List<? extends GuiEventListener> children() {
            return List.of(this.returnButton, this.claimButton, this.destroyButton);
        }

        @Override
        public List<? extends NarratableEntry> narratables() {
            return List.of(this.returnButton, this.claimButton, this.destroyButton);
        }
    }
}
