package com.wuyulbw.dimensionmanagement.client;

import com.mojang.logging.LogUtils;
import com.wuyulbw.dimensionmanagement.worldgen.WorldgenOverrides;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationContext;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.WorldDimensions;
import org.slf4j.Logger;

public final class DimensionWorldgenScreen extends Screen {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int ITEM_HEIGHT = 28;
    private static final int TOGGLE_WIDTH = 44;

    private final CreateWorldScreen parent;
    private final Path sourceFile;
    private final Map<Identifier, Boolean> toggles;
    private final List<DimensionRow> rows;
    private final HeaderAndFooterLayout layout;
    private StringWidget statusWidget;
    private DimensionList list;

    public DimensionWorldgenScreen(CreateWorldScreen parent, WorldCreationContext settings) {
        super(Component.translatable("dimensionmanagement.worldgen.title"));
        this.parent = parent;
        this.sourceFile = resolveSourceFile(parent);
        this.toggles = new LinkedHashMap<>(WorldgenOverrides.read(this.sourceFile));
        this.rows = buildRows(settings, this.toggles);
        this.layout = new HeaderAndFooterLayout(this);
    }

    private static Path resolveSourceFile(CreateWorldScreen parent) {
        Path target = parent.getMinecraft().getLevelSource().getBaseDir()
                .resolve(parent.getUiState().getTargetFolder());
        Path worldFile = WorldgenOverrides.worldFile(target);
        // 重建已有世界时优先编辑世界自己的冻结副本，新世界写全局模板
        return Files.isRegularFile(worldFile) ? worldFile : WorldgenOverrides.globalFile();
    }

    private static List<DimensionRow> buildRows(
            WorldCreationContext settings,
            Map<Identifier, Boolean> toggles
    ) {
        Map<ResourceKey<LevelStem>, LevelStem> dimensions = settings.selectedDimensions().dimensions();
        Map<Identifier, LevelStem> byId = new LinkedHashMap<>();
        for (Map.Entry<ResourceKey<LevelStem>, LevelStem> entry : dimensions.entrySet()) {
            byId.put(entry.getKey().identifier(), entry.getValue());
        }

        LinkedHashSet<Identifier> ids = new LinkedHashSet<>();
        WorldDimensions.keysInOrder(dimensions.keySet()).forEach(key -> ids.add(key.identifier()));
        toggles.keySet().stream()
                .sorted(Comparator.comparing(Identifier::toString))
                .forEach(ids::add);

        List<DimensionRow> rows = new ArrayList<>();
        for (Identifier id : ids) {
            LevelStem stem = byId.get(id);
            rows.add(new DimensionRow(id, describe(stem)));
        }
        return List.copyOf(rows);
    }

    private static Component describe(LevelStem stem) {
        if (stem == null) {
            return Component.translatable("dimensionmanagement.worldgen.not_in_preset");
        }
        String generator = stem.generator().getTypeNameForDataFixer()
                .map(Identifier::toString)
                .orElseGet(() -> stem.generator().getClass().getSimpleName());
        String dimensionType = stem.type().unwrapKey()
                .map(key -> key.identifier().toString())
                .orElse("inline");
        return Component.literal(generator + " | " + dimensionType);
    }

    @Override
    protected void init() {
        LinearLayout header = this.layout.addToHeader(LinearLayout.vertical().spacing(3));
        header.defaultCellSetting().alignHorizontallyCenter();
        header.addChild(new StringWidget(this.getTitle(), this.font));
        header.addChild(new StringWidget(
                320,
                9,
                Component.translatable("dimensionmanagement.worldgen.hint"),
                this.font
        ));
        this.statusWidget = header.addChild(new StringWidget(
                320,
                9,
                Component.empty(),
                this.font
        ));

        this.list = new DimensionList();
        this.layout.addToContents(this.list);

        LinearLayout footer = this.layout.addToFooter(LinearLayout.horizontal().spacing(8));
        footer.addChild(Button.builder(CommonComponents.GUI_DONE, button -> this.onDone()).build());
        footer.addChild(Button.builder(CommonComponents.GUI_CANCEL, button -> this.onClose()).build());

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

    private void onDone() {
        try {
            WorldgenOverrides.write(this.sourceFile, this.toggles);
        } catch (IOException exception) {
            LOGGER.warn("无法保存世界生成配置 {}", this.sourceFile, exception);
            this.statusWidget.setMessage(Component.translatable(
                    "dimensionmanagement.worldgen.save_failed",
                    this.sourceFile.toString()
            ));
            return;
        }
        this.minecraft.setScreen(this.parent);
    }

    @Override
    public void onClose() {
        this.minecraft.setScreen(this.parent);
    }

    private record DimensionRow(Identifier id, Component info) {
    }

    private final class DimensionList extends ContainerObjectSelectionList<DimensionEntry> {
        private DimensionList() {
            super(
                    DimensionWorldgenScreen.this.minecraft,
                    DimensionWorldgenScreen.this.width,
                    DimensionWorldgenScreen.this.layout.getContentHeight(),
                    DimensionWorldgenScreen.this.layout.getHeaderHeight(),
                    ITEM_HEIGHT
            );
            for (DimensionRow row : DimensionWorldgenScreen.this.rows) {
                this.addEntry(new DimensionEntry(row));
            }
        }
    }

    private final class DimensionEntry extends ContainerObjectSelectionList.Entry<DimensionEntry> {
        private final DimensionRow row;
        private final CycleButton<Boolean> toggle;

        private DimensionEntry(DimensionRow row) {
            this.row = row;
            boolean enabled = DimensionWorldgenScreen.this.toggles.getOrDefault(row.id(), true);
            this.toggle = CycleButton.onOffBuilder(enabled)
                    .create(0, 0, TOGGLE_WIDTH, 20, Component.empty(), (button, value) ->
                            DimensionWorldgenScreen.this.toggles.put(row.id(), value));
            this.toggle.setTooltip(Tooltip.create(Component.translatable(
                    "dimensionmanagement.worldgen.structures.tooltip"
            )));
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
            graphics.text(DimensionWorldgenScreen.this.font, Component.literal(this.row.id().toString()), x, y, 0xFFFFFF);
            graphics.text(DimensionWorldgenScreen.this.font, this.row.info(), x, y + 10, 0xA0A0A0);
            this.toggle.setX(this.getContentRight() - TOGGLE_WIDTH - 4);
            this.toggle.setY(this.getContentY() + 4);
            this.toggle.extractRenderState(graphics, mouseX, mouseY, a);
        }

        @Override
        public List<? extends GuiEventListener> children() {
            return List.of(this.toggle);
        }

        @Override
        public List<? extends NarratableEntry> narratables() {
            return List.of(this.toggle);
        }
    }
}
