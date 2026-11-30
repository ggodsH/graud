package com.guardmod;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.logging.LogUtils;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * 守卫模组 —— Minecraft 1.21.1 / NeoForge 21.1.x
 *
 * 用 /guard（或 /守卫）给自己的铁傀儡守卫下指令：
 * 砍树、挖矿、寻找矿物或植物、盖房子、护卫玩家、跟随。
 */
@Mod(GuardMod.MOD_ID)
public class GuardMod {
    public static final String MOD_ID = "guardmod";
    private static final Logger LOGGER = LogUtils.getLogger();

    /** 每个玩家最多一只守卫。仅服务端内存保存，重启世界后需要重新召唤。 */
    private static final Map<UUID, Guard> GUARDS = new HashMap<>();

    public GuardMod(IEventBus modEventBus, ModContainer modContainer) {
        NeoForge.EVENT_BUS.register(this);
    }

    // ---------------------------------------------------------------- 指令

    @SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(root("guard"));
        dispatcher.register(root("守卫"));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> root(String name) {
        LiteralArgumentBuilder<CommandSourceStack> r = Commands.literal(name)
                .executes(c -> help(c.getSource()));

        r.then(Commands.literal("召唤").executes(c -> summon(c.getSource())));
        r.then(Commands.literal("summon").executes(c -> summon(c.getSource())));

        r.then(Commands.literal("砍树").executes(c -> start(c.getSource(), Task.CHOP, "原木")));
        r.then(Commands.literal("chop").executes(c -> start(c.getSource(), Task.CHOP, "原木")));

        r.then(Commands.literal("挖矿")
                .executes(c -> start(c.getSource(), Task.MINE, "矿"))
                .then(Commands.argument("矿物", StringArgumentType.word())
                        .executes(c -> start(c.getSource(), Task.MINE, StringArgumentType.getString(c, "矿物")))));
        r.then(Commands.literal("mine")
                .executes(c -> start(c.getSource(), Task.MINE, "矿"))
                .then(Commands.argument("ore", StringArgumentType.word())
                        .executes(c -> start(c.getSource(), Task.MINE, StringArgumentType.getString(c, "ore")))));

        r.then(Commands.literal("寻找")
                .executes(c -> help(c.getSource()))
                .then(Commands.argument("目标", StringArgumentType.word())
                        .executes(c -> start(c.getSource(), Task.FIND, StringArgumentType.getString(c, "目标")))));
        r.then(Commands.literal("find")
                .executes(c -> help(c.getSource()))
                .then(Commands.argument("target", StringArgumentType.word())
                        .executes(c -> start(c.getSource(), Task.FIND, StringArgumentType.getString(c, "target")))));

        r.then(Commands.literal("建房子").executes(c -> start(c.getSource(), Task.BUILD, "")));
        r.then(Commands.literal("build").executes(c -> start(c.getSource(), Task.BUILD, "")));

        r.then(Commands.literal("护卫").executes(c -> toggleProtect(c.getSource())));
        r.then(Commands.literal("protect").executes(c -> toggleProtect(c.getSource())));

        r.then(Commands.literal("跟随").executes(c -> start(c.getSource(), Task.FOLLOW, "")));
        r.then(Commands.literal("follow").executes(c -> start(c.getSource(), Task.FOLLOW, "")));

        r.then(Commands.literal("停止").executes(c -> stop(c.getSource())));
        r.then(Commands.literal("stop").executes(c -> stop(c.getSource())));

        r.then(Commands.literal("解散").executes(c -> dismiss(c.getSource())));
        r.then(Commands.literal("dismiss").executes(c -> dismiss(c.getSource())));

        r.then(Commands.literal("状态").executes(c -> status(c.getSource())));
        r.then(Commands.literal("status").executes(c -> status(c.getSource())));

        r.then(Commands.literal("帮助").executes(c -> help(c.getSource())));
        r.then(Commands.literal("help").executes(c -> help(c.getSource())));
        return r;
    }

    private static int summon(CommandSourceStack src) {
        ServerPlayer player = src.getPlayer();
        if (player == null) return 1;

        Guard old = GUARDS.get(player.getUUID());
        if (old != null && old.mob != null && !old.mob.isRemoved()) {
            tell(player, "你已经有一只守卫了。用 /guard 解散 可以移除它。");
            return 1;
        }

        ServerLevel level = (ServerLevel) player.level();
        BlockPos pos = player.blockPosition().offset(2, 0, 0);
        Mob mob = Spawn.golem(level, pos);
        if (mob == null) {
            tell(player, "守卫生成失败，换个开阔点的地方再试一次。");
            return 1;
        }

        mob.setCustomName(Component.literal("§6" + player.getName().getString() + " 的守卫"));
        mob.setCustomNameVisible(true);
        mob.setHealth(mob.getMaxHealth());
        Spawn.clearAi(mob);

        GUARDS.put(player.getUUID(), new Guard(player.getUUID(), mob));
        tell(player, "守卫已召唤！默认开启护卫（10 格内主动攻击敌对生物）。");
        tell(player, "输入 /guard 帮助 查看全部指令。");
        return 1;
    }

    private static int start(CommandSourceStack src, Task task, String arg) {
        ServerPlayer player = src.getPlayer();
        if (player == null) return 1;
        Guard g = GUARDS.get(player.getUUID());
        if (g == null || g.mob == null || g.mob.isRemoved()) {
            tell(player, "你还没有守卫，先输入 /guard 召唤");
            return 1;
        }
        g.begin(task, arg, player);
        return 1;
    }

    private static int toggleProtect(CommandSourceStack src) {
        ServerPlayer player = src.getPlayer();
        if (player == null) return 1;
        Guard g = GUARDS.get(player.getUUID());
        if (g == null || g.mob == null || g.mob.isRemoved()) {
            tell(player, "先召唤守卫：/guard 召唤");
            return 1;
        }
        g.protect = !g.protect;
        if (!g.protect) g.mob.getNavigation().stop();
        tell(player, "护卫模式：" + (g.protect ? "开启（10 格内主动攻击敌对生物）" : "关闭"));
        return 1;
    }

    private static int stop(CommandSourceStack src) {
        ServerPlayer player = src.getPlayer();
        if (player == null) return 1;
        Guard g = GUARDS.get(player.getUUID());
        if (g == null) {
            tell(player, "你还没有守卫。");
            return 1;
        }
        g.reset();
        g.task = Task.FOLLOW;
        tell(player, "已停止当前任务，守卫回来跟着你。");
        return 1;
    }

    private static int dismiss(CommandSourceStack src) {
        ServerPlayer player = src.getPlayer();
        if (player == null) return 1;
        Guard g = GUARDS.remove(player.getUUID());
        if (g != null && g.mob != null) {
            g.mob.discard();
            tell(player, "守卫已解散。");
        } else {
            tell(player, "你还没有守卫。");
        }
        return 1;
    }

    private static int status(CommandSourceStack src) {
        ServerPlayer player = src.getPlayer();
        if (player == null) return 1;
        Guard g = GUARDS.get(player.getUUID());
        if (g == null || g.mob == null || g.mob.isRemoved()) {
            tell(player, "还没有守卫。/guard 召唤");
            return 1;
        }
        tell(player, "任务：" + g.taskName() + " ｜ 护卫：" + (g.protect ? "开" : "关")
                + " ｜ 血量：" + (int) g.mob.getHealth() + "/" + (int) g.mob.getMaxHealth());
        return 1;
    }

    private static int help(CommandSourceStack src) {
        ServerPlayer p = src.getPlayer();
        if (p == null) return 1;
        tell(p, "指令：召唤 / 砍树 / 挖矿 [矿物] / 寻找 <目标> / 建房子 / 护卫 / 跟随 / 停止 / 解散 / 状态");
        tell(p, "可找：钻石 铁 金 煤 铜 绿宝石 青金石 红石 石英 下界合金 矿 树 原木");
        tell(p, "植物：蒲公英 虞美人 向日葵 花 树苗 小麦 仙人掌 南瓜 甘蔗");
        return 1;
    }

    private static void tell(ServerPlayer player, String msg) {
        player.sendSystemMessage(Component.literal("§6[守卫] §f" + msg));
    }

    // ---------------------------------------------------------------- 每刻驱动

    @SubscribeEvent
    public void onServerTick(ServerTickEvent.Post event) {
        if (GUARDS.isEmpty()) return;
        MinecraftServer server = event.getServer();
        Iterator<Map.Entry<UUID, Guard>> it = GUARDS.entrySet().iterator();
        while (it.hasNext()) {
            Guard g = it.next().getValue();
            if (g.mob == null || g.mob.isRemoved()) {
                it.remove();
                continue;
            }
            ServerPlayer player = server.getPlayerList().getPlayer(g.owner);
            if (player == null || player.level() != g.mob.level()) continue;
            g.tick(player, (ServerLevel) g.mob.level());
        }
    }

    // ---------------------------------------------------------------- 目标名称表

    private static final Map<String, Set<Block>> TARGETS = new HashMap<>();

    private static final Set<Block> ALL_ORES = Set.of(
            Blocks.COAL_ORE, Blocks.DEEPSLATE_COAL_ORE,
            Blocks.IRON_ORE, Blocks.DEEPSLATE_IRON_ORE,
            Blocks.COPPER_ORE, Blocks.DEEPSLATE_COPPER_ORE,
            Blocks.GOLD_ORE, Blocks.DEEPSLATE_GOLD_ORE,
            Blocks.REDSTONE_ORE, Blocks.DEEPSLATE_REDSTONE_ORE,
            Blocks.EMERALD_ORE, Blocks.DEEPSLATE_EMERALD_ORE,
            Blocks.LAPIS_ORE, Blocks.DEEPSLATE_LAPIS_ORE,
            Blocks.DIAMOND_ORE, Blocks.DEEPSLATE_DIAMOND_ORE,
            Blocks.NETHER_QUARTZ_ORE, Blocks.NETHER_GOLD_ORE,
            Blocks.ANCIENT_DEBRIS);

    private static final Set<Block> FLOWERS = Set.of(
            Blocks.POPPY, Blocks.DANDELION, Blocks.BLUE_ORCHID, Blocks.ALLIUM,
            Blocks.AZURE_BLUET, Blocks.OXEYE_DAISY, Blocks.CORNFLOWER,
            Blocks.LILY_OF_THE_VALLEY, Blocks.SUNFLOWER, Blocks.ROSE_BUSH,
            Blocks.PEONY, Blocks.LILAC);

    private static final Set<Block> SAPLINGS = Set.of(
            Blocks.OAK_SAPLING, Blocks.SPRUCE_SAPLING, Blocks.BIRCH_SAPLING,
            Blocks.JUNGLE_SAPLING, Blocks.ACACIA_SAPLING, Blocks.DARK_OAK_SAPLING);

    static {
        put("钻石", "diamond", Set.of(Blocks.DIAMOND_ORE, Blocks.DEEPSLATE_DIAMOND_ORE));
        put("铁", "iron", Set.of(Blocks.IRON_ORE, Blocks.DEEPSLATE_IRON_ORE));
        put("金", "gold", Set.of(Blocks.GOLD_ORE, Blocks.DEEPSLATE_GOLD_ORE, Blocks.NETHER_GOLD_ORE));
        put("煤", "coal", Set.of(Blocks.COAL_ORE, Blocks.DEEPSLATE_COAL_ORE));
        put("铜", "copper", Set.of(Blocks.COPPER_ORE, Blocks.DEEPSLATE_COPPER_ORE));
        put("绿宝石", "emerald", Set.of(Blocks.EMERALD_ORE, Blocks.DEEPSLATE_EMERALD_ORE));
        put("青金石", "lapis", Set.of(Blocks.LAPIS_ORE, Blocks.DEEPSLATE_LAPIS_ORE));
        put("红石", "redstone", Set.of(Blocks.REDSTONE_ORE, Blocks.DEEPSLATE_REDSTONE_ORE));
        put("石英", "quartz", Set.of(Blocks.NETHER_QUARTZ_ORE));
        put("下界合金", "ancient_debris", Set.of(Blocks.ANCIENT_DEBRIS));
        put("矿", "ore", ALL_ORES);
        put("矿石", "ores", ALL_ORES);
        put("全部矿物", "all", ALL_ORES);

        put("蒲公英", "dandelion", Set.of(Blocks.DANDELION));
        put("虞美人", "poppy", Set.of(Blocks.POPPY));
        put("向日葵", "sunflower", Set.of(Blocks.SUNFLOWER));
        put("花", "flower", FLOWERS);
        put("树苗", "sapling", SAPLINGS);
        put("小麦", "wheat", Set.of(Blocks.WHEAT));
        put("仙人掌", "cactus", Set.of(Blocks.CACTUS));
        put("南瓜", "pumpkin", Set.of(Blocks.PUMPKIN));
        put("甘蔗", "sugar_cane", Set.of(Blocks.SUGAR_CANE));
    }

    private static void put(String cn, String en, Set<Block> blocks) {
        TARGETS.put(cn, blocks);
        TARGETS.put(en.toLowerCase(Locale.ROOT), blocks);
    }

    private static Set<Block> resolve(String key) {
        return TARGETS.getOrDefault(key.toLowerCase(Locale.ROOT).trim(), Set.of());
    }

    /** 运行时反射解析，避免依赖某个具体接口类是否存在的差异。 */
    private static final Class<?> HOSTILE = findHostile();

    private static Class<?> findHostile() {
        for (String name : new String[]{
                "net.minecraft.world.entity.monster.Enemy",
                "net.minecraft.world.entity.monster.Monster"}) {
            try {
                return Class.forName(name);
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static boolean isHostile(Entity entity) {
        return HOSTILE != null && HOSTILE.isInstance(entity);
    }

    // ---------------------------------------------------------------- 守卫状态机

    private enum Task { IDLE, FOLLOW, CHOP, MINE, FIND, BUILD }

    private record Step(BlockPos pos, BlockState state) {
    }

    private static final class Guard {
        final UUID owner;
        final Mob mob;

        Task task = Task.FOLLOW;
        boolean protect = true;

        String arg = "";
        Set<Block> targets = Set.of();
        List<BlockPos> queue;
        int queueIndex;
        List<Step> plan;
        int planIndex;
        BlockPos base;
        int broken;
        int cooldown;
        int workTicks;

        int findMinY, findMaxY, findY;
        boolean findStarted, findDone;

        Guard(UUID owner, Mob mob) {
            this.owner = owner;
            this.mob = mob;
        }

        void begin(Task t, String a, ServerPlayer player) {
            reset();
            this.task = t;
            this.arg = a == null ? "" : a;
            this.targets = resolve(this.arg);
            if ((t == Task.MINE || t == Task.FIND) && targets.isEmpty() && !logTag()) {
                tell(player, "不认识「" + this.arg + "」。输入 /guard 帮助 查看能找什么。");
                this.task = Task.FOLLOW;
                return;
            }
            switch (t) {
                case CHOP -> tell(player, "收到，开始砍树（周围 12 格内的原木，最多 48 段）。");
                case MINE -> tell(player, "收到，开始挖矿：" + label() + "（最多 64 块）。");
                case FIND -> tell(player, "收到，正在逐层搜索 " + label() + " …");
                case BUILD -> tell(player, "收到，开始盖一间 7×7 小木屋。");
                case FOLLOW -> tell(player, "收到，我会跟着你。");
                default -> tell(player, "待命中。");
            }
        }

        private void reset() {
            task = Task.FOLLOW;
            arg = "";
            targets = Set.of();
            queue = null;
            queueIndex = 0;
            plan = null;
            planIndex = 0;
            base = null;
            broken = 0;
            workTicks = 0;
            findMinY = findMaxY = findY = 0;
            findStarted = findDone = false;
        }

        private String label() {
            return arg.isEmpty() ? "目标" : arg;
        }

        private boolean logTag() {
            String k = arg.toLowerCase(Locale.ROOT);
            return k.equals("树") || k.equals("原木") || k.equals("木头")
                    || k.equals("log") || k.equals("logs") || k.equals("wood");
        }

        private String taskName() {
            return switch (task) {
                case CHOP -> "砍树";
                case MINE -> "挖矿";
                case FIND -> "寻找";
                case BUILD -> "建房子";
                case FOLLOW -> "跟随";
                default -> "待命";
            };
        }

        void tick(ServerPlayer player, ServerLevel level) {
            if (cooldown > 0) cooldown--;
            workTicks++;
            if (workTicks % 4 != 0) return; // 每 4 刻做一次工作，省性能

            if (protect && doProtect(player, level)) return;

            switch (task) {
                case FOLLOW -> doFollow(player);
                case CHOP -> doChop(player, level);
                case MINE -> doMine(player, level);
                case FIND -> doFind(player, level);
                case BUILD -> doBuild(player, level);
                default -> mob.getNavigation().stop();
            }
        }

        // 护卫：以玩家为中心 10 格内的敌对生物
        private boolean doProtect(ServerPlayer player, ServerLevel level) {
            AABB box = new AABB(
                    player.getX() - 10, player.getY() - 8, player.getZ() - 10,
                    player.getX() + 10, player.getY() + 8, player.getZ() + 10);
            LivingEntity nearest = null;
            double best = Double.MAX_VALUE;
            for (Entity e : level.getEntities(mob, box,
                    e -> e instanceof LivingEntity && e.isAlive() && isHostile(e))) {
                double d = e.distanceToSqr(player);
                if (d < best) {
                    best = d;
                    nearest = (LivingEntity) e;
                }
            }
            if (nearest == null) return false;

            if (mob.distanceToSqr(nearest) > 6.25) {
                mob.getNavigation().moveTo(nearest.getX(), nearest.getY(), nearest.getZ(), 1.15);
            } else {
                mob.getNavigation().stop();
                if (cooldown <= 0) {
                    mob.swing(InteractionHand.MAIN_HAND);
                    nearest.hurt(mob.damageSources().mobAttack(mob), 9.0f);
                    cooldown = 12;
                }
            }
            return true;
        }

        private void doFollow(ServerPlayer player) {
            double d = mob.distanceToSqr(player);
            if (d > 16) {
                mob.getNavigation().moveTo(player.getX(), player.getY(), player.getZ(), 1.0);
            } else if (d < 6.25) {
                mob.getNavigation().stop();
            }
        }

        private void walkTo(BlockPos p) {
            mob.getNavigation().moveTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, 1.0);
        }

        private void ensureQueue(ServerLevel level, int radius, Predicate<BlockState> filter) {
            if (queue != null) return;
            queue = new ArrayList<>();
            BlockPos c = mob.blockPosition();
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dx = -radius; dx <= radius; dx++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        BlockPos p = c.offset(dx, dy, dz);
                        if (p.getY() < level.getMinBuildHeight() || p.getY() > level.getMaxBuildHeight()) {
                            continue;
                        }
                        if (filter.test(level.getBlockState(p))) queue.add(p);
                    }
                }
            }
            queueIndex = 0;
        }

        private void doChop(ServerPlayer player, ServerLevel level) {
            ensureQueue(level, 12, s -> s.is(BlockTags.LOGS));
            while (queueIndex < queue.size()) {
                BlockPos p = queue.get(queueIndex++);
                if (!level.getBlockState(p).is(BlockTags.LOGS)) continue;
                walkTo(p);
                level.destroyBlock(p, true, mob);
                broken++;
                if (broken % 8 == 0) tell(player, "已砍 " + broken + " 段原木…");
                if (broken >= 48) break;
                return;
            }
            finish(player, "砍树完成，共 " + broken + " 段原木，木头掉在地上啦。");
        }

        private void doMine(ServerPlayer player, ServerLevel level) {
            ensureQueue(level, 14, s -> targets.contains(s.getBlock()));
            while (queueIndex < queue.size()) {
                BlockPos p = queue.get(queueIndex++);
                if (!targets.contains(level.getBlockState(p).getBlock())) continue;
                walkTo(p);
                level.destroyBlock(p, true, mob);
                broken++;
                if (broken % 8 == 0) tell(player, "已挖 " + broken + " 块矿石…");
                if (broken >= 64) break;
                return;
            }
            finish(player, "挖矿完成，共 " + broken + " 块 " + label() + "，矿物掉在地上啦。");
        }

        // 逐层扫描，每刻只查几层，不卡服；从玩家上方一直扫到地底
        private void doFind(ServerPlayer player, ServerLevel level) {
            if (findDone) return;
            if (!findStarted) {
                findStarted = true;
                int cy = mob.blockPosition().getY();
                findMinY = Math.max(level.getMinBuildHeight(), cy - 64);
                findMaxY = Math.min(level.getMaxBuildHeight(), cy + 24);
                findY = findMaxY;
                tell(player, "从 " + findMaxY + " 层往下扫到 " + findMinY + " 层，稍等几秒…");
            }

            BlockPos c = mob.blockPosition();
            int layers = 0;
            while (findY >= findMinY && layers < 4) {
                for (int dx = -16; dx <= 16; dx++) {
                    for (int dz = -16; dz <= 16; dz++) {
                        BlockPos p = c.offset(dx, findY - c.getY(), dz);
                        if (p.getY() < level.getMinBuildHeight() || p.getY() > level.getMaxBuildHeight()) {
                            continue;
                        }
                        BlockState s = level.getBlockState(p);
                        boolean hit = logTag() ? s.is(BlockTags.LOGS) : targets.contains(s.getBlock());
                        if (hit) {
                            found(player, p);
                            return;
                        }
                    }
                }
                findY--;
                layers++;
            }
            if (findY < findMinY) {
                findDone = true;
                finish(player, "扫描完毕，附近没找到 " + label() + "，换个地方再试。");
            }
        }

        private void found(ServerPlayer player, BlockPos p) {
            double d = Math.sqrt(mob.distanceToSqr(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5));
            tell(player, "§a找到 " + label() + "！坐标 §e" + p.getX() + ", " + p.getY() + ", " + p.getZ()
                    + " §f（约 " + (int) d + " 格外）");
            walkTo(p);
            findDone = true;
            task = Task.FOLLOW;
        }

        private void doBuild(ServerPlayer player, ServerLevel level) {
            if (plan == null) {
                plan = buildPlan();
                // 先把守卫挪到屋外，别把自己砌进墙里
                Spawn.teleport(mob, base.getX() + 3.5, base.getY() + 1, base.getZ() - 2.5);
            }
            int n = 0;
            while (planIndex < plan.size() && n < 16) {
                Step s = plan.get(planIndex++);
                level.setBlockAndUpdate(s.pos(), s.state());
                n++;
            }
            if (planIndex >= plan.size()) {
                plan = null;
                finish(player, "房子盖好啦！7×7 小木屋，带门洞、玻璃窗和工作台。");
            }
        }

        private List<Step> buildPlan() {
            List<Step> steps = new ArrayList<>();
            base = mob.blockPosition().offset(1, 0, 1);
            BlockState air = Blocks.AIR.defaultBlockState();
            BlockState floor = Blocks.OAK_PLANKS.defaultBlockState();
            BlockState wall = Blocks.OAK_PLANKS.defaultBlockState();
            BlockState corner = Blocks.OAK_LOG.defaultBlockState();
            BlockState glass = Blocks.GLASS.defaultBlockState();

            // 先把 7×7×5 的空间清干净
            for (int y = 0; y <= 4; y++) {
                for (int x = 0; x <= 6; x++) {
                    for (int z = 0; z <= 6; z++) {
                        steps.add(new Step(base.offset(x, y, z), air));
                    }
                }
            }
            // 地板
            for (int x = 0; x <= 6; x++) {
                for (int z = 0; z <= 6; z++) {
                    steps.add(new Step(base.offset(x, 0, z), floor));
                }
            }
            // 四壁（高 3 格），正面留门洞，两侧留玻璃窗
            for (int y = 1; y <= 3; y++) {
                for (int x = 0; x <= 6; x++) {
                    for (int z = 0; z <= 6; z++) {
                        if (x != 0 && x != 6 && z != 0 && z != 6) continue;
                        if (z == 0 && x == 3 && y <= 2) continue; // 门洞
                        if (y == 2 && (z == 0 || z == 6) && (x == 1 || x == 5)) {
                            steps.add(new Step(base.offset(x, y, z), glass));
                        } else {
                            steps.add(new Step(base.offset(x, y, z),
                                    (y == 1 || y == 3 || x == 0 || x == 6) ? corner : wall));
                        }
                    }
                }
            }
            // 平屋顶
            for (int x = 0; x <= 6; x++) {
                for (int z = 0; z <= 6; z++) {
                    steps.add(new Step(base.offset(x, 4, z), floor));
                }
            }
            // 室内：火把 + 工作台
            steps.add(new Step(base.offset(1, 1, 1), Blocks.TORCH.defaultBlockState()));
            steps.add(new Step(base.offset(5, 1, 5), Blocks.CRAFTING_TABLE.defaultBlockState()));
            return steps;
        }

        private void finish(ServerPlayer player, String msg) {
            tell(player, msg);
            reset();
        }
    }

    // ---------------------------------------------------------------- 兼容层
    // 不同 1.21.1 构建里实体生成 / 加进世界的方法名略有差异，用反射兼容，
    // 避免因为一个方法名变动导致整个模组编译或运行失败。

    private static final class Spawn {
        static Mob golem(ServerLevel level, BlockPos pos) {
            for (Method m : EntityType.class.getMethods()) {
                if (!m.getName().equals("spawn")) continue;
                Object[] args = argsFor(m.getParameterTypes(), level, pos);
                if (args == null) continue;
                try {
                    Object o = m.invoke(EntityType.IRON_GOLEM, args);
                    if (o instanceof Mob mob) return mob;
                } catch (Throwable ignored) {
                }
            }
            for (Method m : EntityType.class.getMethods()) {
                if (!m.getName().equals("create")) continue;
                Object[] args = argsFor(m.getParameterTypes(), level, pos);
                if (args == null) continue;
                try {
                    Object o = m.invoke(EntityType.IRON_GOLEM, args);
                    if (o instanceof Mob mob && add(level, mob, pos)) return mob;
                } catch (Throwable ignored) {
                }
            }
            LOGGER.warn("[守卫] 无法生成守卫实体，请确认 NeoForge 版本为 21.1.x");
            return null;
        }

        private static Object[] argsFor(Class<?>[] types, ServerLevel level, BlockPos pos) {
            Object[] args = new Object[types.length];
            for (int i = 0; i < types.length; i++) {
                Class<?> t = types[i];
                if (t.isInstance(level)) args[i] = level;
                else if (t.isInstance(pos)) args[i] = pos;
                else if (t == Level.class) args[i] = level;
                else if (t.isEnum() && t.getEnumConstants().length > 0) args[i] = t.getEnumConstants()[0];
                else return null;
            }
            return args;
        }

        private static boolean add(ServerLevel level, Mob mob, BlockPos pos) {
            teleport(mob, pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
            for (String name : new String[]{"addFreshEntity", "addEntity"}) {
                try {
                    Method m = level.getClass().getMethod(name, Entity.class);
                    m.invoke(level, mob);
                    return true;
                } catch (Throwable ignored) {
                }
            }
            return false;
        }

        static void teleport(Mob mob, double x, double y, double z) {
            for (String name : new String[]{"teleportTo", "setPos", "moveTo"}) {
                try {
                    Method m = mob.getClass().getMethod(name, double.class, double.class, double.class);
                    m.invoke(mob, x, y, z);
                    return;
                } catch (Throwable ignored) {
                }
            }
        }

        static void clearAi(Mob mob) {
            for (String fieldName : new String[]{"goalSelector", "targetSelector"}) {
                try {
                    Field field = Mob.class.getDeclaredField(fieldName);
                    field.setAccessible(true);
                    Object selector = field.get(mob);
                    for (String methodName : new String[]{"removeAllGoals", "clearGoals"}) {
                        try {
                            Method m = selector.getClass().getMethod(methodName);
                            m.invoke(selector);
                            break;
                        } catch (Throwable ignored) {
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
        }
    }
}
