package com.wuyulbw.dimensionmanagement.quarantine;

import com.wuyulbw.dimensionmanagement.audit.QuarantineAuditLog;
import com.wuyulbw.dimensionmanagement.content.ContentPolicyService;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permission;
import net.minecraft.server.permissions.PermissionLevel;

public final class QuarantineActions {
    public record Result(boolean success, String message) {
    }

    private QuarantineActions() {
    }

    public static boolean canOpen(ServerPlayer actor) {
        return hasLevel(actor, 4);
    }

    public static Result returnEntry(
            ServerPlayer actor,
            String id,
            boolean claim,
            ContentPolicyService policy
    ) {
        if (!hasLevel(actor, 4)) {
            return failure("没有权限操作暂存区");
        }
        MinecraftServer server = actor.level().getServer();
        if (server == null) {
            return failure("服务器不可用");
        }
        QuarantineStore store = QuarantineStore.get(server);
        QuarantineStore.Entry entry = store.find(id);
        if (entry == null) {
            return failure("找不到暂存条目 " + id);
        }

        ServerPlayer target;
        boolean ownEntry = entry.player().equals(actor.getUUID());
        if (claim) {
            if (!ownEntry && !hasLevel(actor, 4)) {
                return failure(entry.player().equals(QuarantineStore.SYSTEM_PLAYER)
                        ? "系统条目需要管理员权限"
                        : "该条目属于其他玩家，只能本人领取或由管理员处理");
            }
            target = actor;
        } else {
            if (entry.player().equals(QuarantineStore.SYSTEM_PLAYER)) {
                return failure("系统条目没有归属玩家，请用领取或销毁");
            }
            target = server.getPlayerList().getPlayer(entry.player());
        }
        if (target == null) {
            return failure("目标玩家不在线，请让本人领取或等玩家上线");
        }

        int moved = store.giveTo(target, id, policy);
        if (moved == 0) {
            return failure("背包已满或当前维度不允许该物品");
        }

        String action = claim ? (ownEntry ? "claim" : "admin_claim") : "return";
        String message = (claim && !ownEntry ? "管理员已领取 " : "已返还 ")
                + moved + " 件物品给 " + target.getName().getString();
        QuarantineAuditLog.log(server, actor, action, entry, target.getName().getString(), moved, message);
        return new Result(true, message);
    }

    public static Result transfer(
            ServerPlayer actor,
            String id,
            ServerPlayer target,
            ContentPolicyService policy
    ) {
        if (!hasLevel(actor, 4)) {
            return failure("没有权限操作暂存区");
        }
        if (actor.getUUID().equals(target.getUUID())) {
            return failure("不能转移给自己");
        }
        MinecraftServer server = actor.level().getServer();
        if (server == null) {
            return failure("服务器不可用");
        }
        QuarantineStore store = QuarantineStore.get(server);
        QuarantineStore.Entry entry = store.find(id);
        if (entry == null) {
            return failure("找不到暂存条目 " + id);
        }
        Result denied = requireOwnershipOrAdmin(actor, entry, "转移");
        if (denied != null) {
            return denied;
        }
        int moved = store.giveTo(target, id, policy);
        if (moved == 0) {
            return failure("目标背包已满或目标维度不允许该物品");
        }
        String message = "已转移 " + moved + " 件物品给 " + target.getName().getString();
        QuarantineAuditLog.log(server, actor, "transfer", entry, target.getName().getString(), moved, message);
        return new Result(true, message);
    }

    public static Result destroy(ServerPlayer actor, String id) {
        if (!hasLevel(actor, 4)) {
            return failure("没有权限操作暂存区");
        }
        MinecraftServer server = actor.level().getServer();
        if (server == null) {
            return failure("服务器不可用");
        }
        QuarantineStore store = QuarantineStore.get(server);
        QuarantineStore.Entry entry = store.find(id);
        if (entry == null) {
            return failure("找不到暂存条目 " + id);
        }
        // GUI 和聊天菜单都没有二次确认，这里不能低成本补确认，只能收紧权限：非本人条目要三级
        Result denied = requireOwnershipOrAdmin(actor, entry, "销毁");
        if (denied != null) {
            return denied;
        }
        if (store.remove(id) == null) {
            return failure("找不到暂存条目 " + id);
        }
        String message = "已销毁暂存条目 " + id;
        QuarantineAuditLog.log(server, actor, "destroy", entry, "", 0, message);
        return new Result(true, message);
    }

    // 自己的条目二级就能处理，他人或系统条目必须三级，和 claim 的规则保持一致
    private static Result requireOwnershipOrAdmin(
            ServerPlayer actor,
            QuarantineStore.Entry entry,
            String action
    ) {
        if (entry.player().equals(actor.getUUID()) || hasLevel(actor, 4)) {
            return null;
        }
        return failure(entry.player().equals(QuarantineStore.SYSTEM_PLAYER)
                ? "系统条目需要管理员权限"
                : "该条目属于其他玩家，只能本人" + action + "或由管理员处理");
    }

    private static boolean hasLevel(ServerPlayer actor, int level) {
        return actor.permissions().hasPermission(
                new Permission.HasCommandLevel(PermissionLevel.byId(level))
        );
    }

    private static Result failure(String message) {
        return new Result(false, message);
    }
}
