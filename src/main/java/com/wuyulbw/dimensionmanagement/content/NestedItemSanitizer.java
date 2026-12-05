package com.wuyulbw.dimensionmanagement.content;

import com.wuyulbw.dimensionmanagement.quarantine.QuarantineStore;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.access.ItemAccess;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.item.ItemUtil;
import net.neoforged.neoforge.transfer.transaction.Transaction;

public final class NestedItemSanitizer {
    private static final int MAX_DEPTH = 6;

    private NestedItemSanitizer() {
    }

    public record Result(ItemStack stack, int removed) {
    }

    public static Result sanitizeStack(
            ServerLevel level,
            ServerPlayer owner,
            ItemStack stack,
            ContentPolicyService policy,
            QuarantineStore store,
            String reason,
            boolean playerOwned,
            int depth
    ) {
        if (stack.isEmpty()) {
            return new Result(ItemStack.EMPTY, 0);
        }
        Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id != null && !policy.isAllowed(level, id, ContentPolicyService.CATEGORY_ITEMS)) {
            quarantine(level, owner, store, stack.copy(), reason, playerOwned);
            return new Result(ItemStack.EMPTY, 1);
        }
        if (depth <= 0) {
            return new Result(stack.copy(), 0);
        }

        ItemStack result = stack.copy();
        int removed = sanitizeContainerComponent(
                level, owner, result, policy, store, reason, playerOwned, depth
        );
        removed += sanitizeBundleComponent(
                level, owner, result, policy, store, reason, playerOwned, depth
        );
        removed += sanitizeItemCapability(level, owner, result, policy, store, reason, playerOwned);
        return new Result(result, removed);
    }

    public static int sanitizeContainer(
            ServerLevel level,
            ServerPlayer owner,
            Container container,
            ContentPolicyService policy,
            QuarantineStore store,
            String reason,
            boolean playerOwned
    ) {
        int removed = 0;
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack original = container.getItem(slot);
            if (original.isEmpty()) {
                continue;
            }
            Result result = sanitizeStack(
                    level, owner, original, policy, store, reason, playerOwned, MAX_DEPTH
            );
            if (result.stack().isEmpty()) {
                container.setItem(slot, ItemStack.EMPTY);
                container.setChanged();
                removed += result.removed();
            } else if (!ItemStack.matches(result.stack(), original)) {
                container.setItem(slot, result.stack());
                container.setChanged();
                removed += result.removed();
            }
        }
        return removed;
    }

    public static int sanitizeEntity(
            ServerLevel level,
            Entity entity,
            ContentPolicyService policy,
            QuarantineStore store,
            String reason
    ) {
        int removed = 0;
        if (entity instanceof Container container) {
            removed += sanitizeContainer(level, null, container, policy, store, reason, false);
        }
        var handler = entity.getCapability(Capabilities.Item.ENTITY);
        if (handler != null) {
            removed += sanitizeHandler(level, handler, policy, store, reason);
        }
        var automationHandler = entity.getCapability(Capabilities.Item.ENTITY_AUTOMATION, null);
        if (automationHandler != null) {
            removed += sanitizeHandler(level, automationHandler, policy, store, reason);
        }
        return removed;
    }

    public static int sanitizeItemEntity(
            ServerLevel level,
            ItemEntity entity,
            ContentPolicyService policy,
            QuarantineStore store,
            String reason
    ) {
        ItemStack stack = entity.getItem();
        if (stack.isEmpty()) {
            return 0;
        }
        Result result = sanitizeStack(level, null, stack, policy, store, reason, false, MAX_DEPTH);
        if (result.stack().isEmpty()) {
            entity.discard();
            return result.removed();
        }
        if (!ItemStack.matches(result.stack(), stack)) {
            entity.setItem(result.stack());
        }
        return result.removed();
    }

    public static int sanitizeHandler(
            ServerLevel level,
            net.neoforged.neoforge.transfer.ResourceHandler<ItemResource> handler,
            ContentPolicyService policy,
            QuarantineStore store,
            String reason
    ) {
        int removed = 0;
        for (int slot = 0; slot < handler.size(); slot++) {
            ItemStack nested = ItemUtil.getStack(handler, slot);
            if (nested.isEmpty()) {
                continue;
            }
            Identifier id = BuiltInRegistries.ITEM.getKey(nested.getItem());
            if (id == null || policy.isAllowed(level, id, ContentPolicyService.CATEGORY_ITEMS)) {
                continue;
            }
            ItemResource resource = ItemResource.of(nested);
            try (Transaction transaction = Transaction.openRoot()) {
                int extracted = handler.extract(slot, resource, nested.getCount(), transaction);
                if (extracted <= 0) {
                    continue;
                }
                transaction.commit();
                store.quarantineSystem(
                        level.dimension().identifier(),
                        resource.toStack(extracted),
                        reason
                );
                removed++;
            }
        }
        return removed;
    }

    private static int sanitizeItemCapability(
            ServerLevel level,
            ServerPlayer owner,
            ItemStack stack,
            ContentPolicyService policy,
            QuarantineStore store,
            String reason,
            boolean playerOwned
    ) {
        if (stack.isEmpty()) {
            return 0;
        }
        ResourceHandler<ItemResource> handler = stack.getCapability(
                Capabilities.Item.ITEM,
                ItemAccess.forStack(stack)
        );
        if (handler == null) {
            return 0;
        }
        int removed = 0;
        for (int slot = 0; slot < handler.size(); slot++) {
            ItemStack nested = ItemUtil.getStack(handler, slot);
            if (nested.isEmpty()) {
                continue;
            }
            Identifier id = BuiltInRegistries.ITEM.getKey(nested.getItem());
            if (id == null || policy.isAllowed(level, id, ContentPolicyService.CATEGORY_ITEMS)) {
                continue;
            }
            ItemResource resource = ItemResource.of(nested);
            try (Transaction transaction = Transaction.openRoot()) {
                int extracted = handler.extract(slot, resource, nested.getCount(), transaction);
                if (extracted <= 0) {
                    continue;
                }
                transaction.commit();
                quarantine(
                        level,
                        owner,
                        store,
                        resource.toStack(extracted),
                        reason,
                        playerOwned
                );
                removed++;
            }
        }
        return removed;
    }

    private static int sanitizeContainerComponent(
            ServerLevel level,
            ServerPlayer owner,
            ItemStack stack,
            ContentPolicyService policy,
            QuarantineStore store,
            String reason,
            boolean playerOwned,
            int depth
    ) {
        ItemContainerContents contents = stack.get(DataComponents.CONTAINER);
        if (contents == null) {
            return 0;
        }
        List<ItemStack> items = contents.allItemsCopyStream()
                .collect(Collectors.toCollection(ArrayList::new));
        int removed = 0;
        boolean changed = false;
        for (int index = 0; index < items.size(); index++) {
            ItemStack nested = items.get(index);
            if (nested.isEmpty()) {
                continue;
            }
            Result result = sanitizeStack(
                    level, owner, nested, policy, store, reason, playerOwned, depth - 1
            );
            if (result.stack().isEmpty()) {
                items.set(index, ItemStack.EMPTY);
                removed += result.removed();
                changed = true;
            } else if (!ItemStack.matches(result.stack(), nested)) {
                items.set(index, result.stack());
                removed += result.removed();
                changed = true;
            }
        }
        if (changed) {
            stack.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(items));
        }
        return removed;
    }

    private static int sanitizeBundleComponent(
            ServerLevel level,
            ServerPlayer owner,
            ItemStack stack,
            ContentPolicyService policy,
            QuarantineStore store,
            String reason,
            boolean playerOwned,
            int depth
    ) {
        BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle == null) {
            return 0;
        }
        List<ItemStack> items = bundle.itemCopyStream().collect(Collectors.toCollection(ArrayList::new));
        List<ItemStackTemplate> kept = new ArrayList<>();
        int removed = 0;
        boolean changed = false;
        for (ItemStack nested : items) {
            Result result = sanitizeStack(
                    level, owner, nested, policy, store, reason, playerOwned, depth - 1
            );
            if (result.stack().isEmpty()) {
                removed += result.removed();
                changed = true;
                continue;
            }
            if (!ItemStack.matches(result.stack(), nested)) {
                changed = true;
                removed += result.removed();
            }
            kept.add(ItemStackTemplate.fromNonEmptyStack(result.stack()));
        }
        if (changed) {
            stack.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(kept));
        }
        return removed;
    }

    private static void quarantine(
            ServerLevel level,
            ServerPlayer owner,
            QuarantineStore store,
            ItemStack stack,
            String reason,
            boolean playerOwned
    ) {
        if (playerOwned && owner != null) {
            store.quarantine(owner, level.dimension().identifier(), stack, reason);
        } else {
            store.quarantineSystem(level.dimension().identifier(), stack, reason);
        }
    }
}
