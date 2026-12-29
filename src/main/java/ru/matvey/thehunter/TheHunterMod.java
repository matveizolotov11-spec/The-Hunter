package ru.matvey.thehunter;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.block.BedBlock;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.server.boss.ServerBossBar;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class TheHunterMod implements ModInitializer {
    public static final String MOD_ID = "thehunter";
    private static final Map<UUID, StoryProgress> PLAYERS = new ConcurrentHashMap<>();

    @Override public void onInitialize() {
        ServerMessageEvents.CHAT_MESSAGE.register((message, sender, params) -> {
            StoryProgress p = PLAYERS.get(sender.getUuid());
            if (p != null && p.stage == -1 && isYes(message.getContent().getString())) {
                p.stage = 0;
                sender.sendMessage(Text.literal("Незнакомец: «Тогда докажи, что достоин. Построй убежище, поставь кровать и сундук.»").formatted(Formatting.GOLD), false);
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(TheHunterMod::tick);
    }

    private static boolean isYes(String raw) {
        String s = raw.trim().toLowerCase(java.util.Locale.ROOT).replace("ё", "е");
        return s.matches("^(да|давай|конечно|хочу|согласен|погнали|ок|okay|yes)([.!?, ]|$).*");
    }

    private static void tick(net.minecraft.server.MinecraftServer server) {
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            StoryProgress p = PLAYERS.computeIfAbsent(player.getUuid(), id -> new StoryProgress(player.getBlockPos()));
            ServerWorld world = player.getServerWorld();
            p.ticks++;
            if (!p.introShown) {
                p.introShown = true;
                p.stage = -1;
                player.sendMessage(Text.literal("Незнакомец в чёрном: «Привет, путник. Хочешь пройти мои испытания?» Напиши в чат: да / давай / конечно.").formatted(Formatting.DARK_GRAY), false);
            }
            if (p.ticks % 40 == 0 && p.stage >= 0) player.sendMessage(Text.literal(p.objective()).formatted(Formatting.RED), true);
            switch (p.stage) {
                case -1 -> { }
                case 0 -> {
                    if (hasBedNearby(world, player.getBlockPos(), 12) && hasBlockNearby(world, player.getBlockPos(), Blocks.CHEST, 12)) {
                        p.stage = 1;
                        player.sendMessage(Text.literal("Незнакомец: «Неплохо. Теперь переживи ночь. Не доверяй тишине…»").formatted(Formatting.GOLD), false);
                    }
                }
                case 1 -> {
                    long time = world.getTimeOfDay() % 24000L;
                    if (!p.hunterSpawned && time >= 13000L) {
                        MobEntity mob = spawn(world, player, 14, 0, 14, "ОХОТНИК");
                        if (mob != null) {
                            p.hunterUuid = mob.getUuid(); p.hunterSpawned = true;
                            world.playSound(null, player.getBlockPos(), SoundEvents.ENTITY_WARDEN_ROAR, SoundCategory.HOSTILE, 1.0F, 0.65F);
                            player.sendMessage(Text.literal("КТО-ТО ИДЁТ ЗА ТОБОЙ. ПЕРЕЖИВИ НОЧЬ!").formatted(Formatting.DARK_RED), false);
                        }
                    }
                    if (player.isSleeping()) p.slept = true;
                    if (p.slept && !player.isSleeping()) {
                        remove(world, p.hunterUuid); p.hunterUuid = null; p.hunterSpawned = false;
                        p.stage = 2; p.startPos = player.getBlockPos();
                        player.sendMessage(Text.literal("Ты проснулся. На стене появилась надпись: «Я ЗНАЮ, ГДЕ ТЫ ЖИВЁШЬ»").formatted(Formatting.DARK_RED), false);
                    }
                }
                case 2 -> {
                    if (player.getBlockPos().getSquaredDistance(p.startPos) >= 48L * 48L) {
                        p.stage = 3;
                        player.sendMessage(Text.literal("Ты находишь старую метку на земле. Из темноты доносится рёв…").formatted(Formatting.DARK_RED), false);
                        world.playSound(null, player.getBlockPos(), SoundEvents.ENTITY_WARDEN_ROAR, SoundCategory.HOSTILE, 1.4F, 0.55F);
                    }
                }
                case 3 -> {
                    if (!p.hunterSpawned) {
                        MobEntity boss = spawn(world, player, -5, 0, -5, "ОХОТНИК — ПОСЛЕДНЯЯ ФОРМА");
                        if (boss != null) {
                            boss.getAttributeInstance(EntityAttributes.MAX_HEALTH).setBaseValue(160.0);
                            boss.setHealth(160.0F);
                            boss.getAttributeInstance(EntityAttributes.ATTACK_DAMAGE).setBaseValue(12.0);
                            boss.getAttributeInstance(EntityAttributes.MOVEMENT_SPEED).setBaseValue(0.34);
                            p.hunterUuid = boss.getUuid(); p.hunterSpawned = true;
                            p.bossBar = new ServerBossBar(Text.literal("ОХОТНИК").formatted(Formatting.DARK_RED), ServerBossBar.Color.RED, ServerBossBar.Style.PROGRESS);
                            p.bossBar.setPercent(1.0F); p.bossBar.addPlayer(player);
                            player.sendMessage(Text.literal("ОН БОЛЬШЕ НЕ ПРЯЧЕТСЯ. УБЕЙ ЕГО!").formatted(Formatting.DARK_RED), false);
                            world.playSound(null, player.getBlockPos(), SoundEvents.ENTITY_WARDEN_ROAR, SoundCategory.HOSTILE, 2.0F, 0.5F);
                        }
                    } else {
                        var entity = world.getEntity(p.hunterUuid);
                        if (entity instanceof MobEntity mob && p.bossBar != null) p.bossBar.setPercent(Math.max(0.0F, mob.getHealth() / mob.getMaxHealth()));
                        if (entity == null || !entity.isAlive()) {
                            if (p.bossBar != null) { p.bossBar.removePlayer(player); p.bossBar = null; }
                            p.stage = 4;
                            player.giveItemStack(new ItemStack(Items.NETHER_STAR));
                            player.giveItemStack(new ItemStack(Items.DIAMOND, 16));
                            player.sendMessage(Text.literal("ОХОТНИК ПОВЕРЖЕН. Ты получил трофеи.").formatted(Formatting.GOLD), false);
                            player.sendMessage(Text.literal("К О Н Е Ц").formatted(Formatting.DARK_PURPLE, Formatting.BOLD), false);
                        }
                    }
                }
                case 4 -> { }
                default -> p.stage = -1;
            }
        }
    }

    private static MobEntity spawn(ServerWorld world, ServerPlayerEntity player, int dx, int dy, int dz, String name) {
        MobEntity mob = EntityType.HUSK.create(world, SpawnReason.EVENT);
        if (mob == null) return null;
        mob.refreshPositionAndAngles(player.getBlockPos().add(dx, dy, dz), 0, 0);
        mob.setCustomName(Text.literal(name).formatted(Formatting.DARK_RED, Formatting.BOLD));
        mob.setCustomNameVisible(true); mob.setPersistent(); world.spawnEntity(mob);
        return mob;
    }
    private static void remove(ServerWorld world, UUID id) {
        if (id != null) { var e = world.getEntity(id); if (e != null) e.discard(); }
    }
    private static boolean hasBedNearby(ServerWorld w, BlockPos c, int r) {
        for (BlockPos pos : BlockPos.iterate(c.add(-r,-4,-r), c.add(r,4,r)))
            if (w.getBlockState(pos).getBlock() instanceof BedBlock) return true;
        return false;
    }
    private static boolean hasBlockNearby(ServerWorld w, BlockPos c, net.minecraft.block.Block b, int r) {
        for (BlockPos pos : BlockPos.iterate(c.add(-r,-4,-r), c.add(r,4,r)))
            if (w.getBlockState(pos).isOf(b)) return true;
        return false;
    }
    private static final class StoryProgress {
        int stage = -1; long ticks; BlockPos startPos; UUID hunterUuid;
        boolean hunterSpawned, slept, introShown; ServerBossBar bossBar;
        StoryProgress(BlockPos pos) { startPos = pos; }
        String objective() {
            return switch(stage) {
                case 0 -> "ЦЕЛЬ: построй убежище, поставь кровать и сундук.";
                case 1 -> "ЦЕЛЬ: переживи ночь и поспи до утра.";
                case 2 -> "ЦЕЛЬ: отойди от убежища минимум на 48 блоков.";
                case 3 -> "ЦЕЛЬ: убей Охотника.";
                case 4 -> "КОНЕЦ — история The Hunter завершена.";
                default -> "ЦЕЛЬ: ответь Незнакомцу «да».";
            };
        }
    }
}