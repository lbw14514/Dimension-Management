package com.wuyulbw.dimensionmanagement.compat;

import java.util.List;

public final class CompatibilityCatalog {
    public record Entry(String name, String modId, String mode, String status) {
    }

    public static final List<Entry> ENTRIES = List.of(
            new Entry("原版维度/数据包", "", "数据包生成、结构开关、existing 规则", "已实现"),
            new Entry("Waystones", "waystones", "选择器过滤、服务端拦截、travel 开关", "兼容，未实机传送"),
            new Entry("Balm", "balm", "Waystones 依赖，随 Waystones 加载", "无直接 hook"),
            new Entry("Shogi", "shogi", "Waystones 依赖，随 Waystones 加载", "无直接 hook"),
            new Entry("Curios", "curios", "逐维度饰品栏、sidecar 崩溃恢复", "已实现，未实机"),
            new Entry("FTB Quests", "ftbquests", "奖励发放后清洗并进暂存区", "兼容，未实机"),
            new Entry("FTB Teams", "ftbteams", "团队数据全局，没有直接 hook", "靠内容策略和审计"),
            new Entry("Create", "create", "内容策略和审计，不接管 contraption", "部分"),
            new Entry("Sophisticated Backpacks", "sophisticatedbackpacks", "物品能力嵌套清洗", "部分"),
            new Entry("Travelers Backpack", "travelersbackpack", "物品能力嵌套清洗", "部分"),
            new Entry("AE2", "ae2", "容器和物品能力审计", "部分"),
            new Entry("Refined Storage", "refinedstorage", "容器和物品能力审计", "部分"),
            new Entry("Mekanism", "mekanism", "容器、能量、流体审计", "部分"),
            new Entry("Pipez", "pipez", "管道传输不拦，靠审计和区块清理", "部分"),
            new Entry("Lootr", "lootr", "战利品容器审计", "部分"),
            new Entry("TerraBlender", "terrablender", "数据包世界生成，不直接 hook", "兼容边界"),
            new Entry("FTB Chunks", "ftbchunks", "领地不接管，靠权限和审计", "兼容边界"),
            new Entry("JEI/REI", "jei", "不隐藏创造物品栏和 JEI", "范围外"),
            new Entry("墓碑/死亡模组", "", "死亡克隆恢复，墓碑内容未适配", "部分"),
            new Entry("潜影盒/收纳袋", "", "原版容器组件递归清洗", "已实现"),
            new Entry("漏斗/自动化容器", "", "容器审计和区块清理", "已实现"),
            new Entry("传送门/传送模组", "", "Waystones 有 hook，其他传送未拦截", "部分"),
            new Entry("客户端背包整理", "", "服务端不依赖客户端整理模组", "兼容")
    );

    private CompatibilityCatalog() {
    }
}
