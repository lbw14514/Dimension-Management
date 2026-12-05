package com.wuyulbw.dimensionmanagement.catalog;

import net.minecraft.resources.Identifier;

public record DimensionSummary(Identifier id, boolean loaded, String dimensionType) {
}
