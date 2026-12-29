package ru.matvey.thehunter;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.block.BlockState;
import net.minecraft.block.BedBlock;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class TheHunterMod implements ModInitializer {
    public static final String MOD_ID = "thehunter";
    private static final Map<UUID, StoryProgress> PLAYERS = new ConcurrentHashMap<>();

    @Override
    public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(TheHunterMod::tick);
    }

    private static void tick(MinecraftServer server) {
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            StoryProgress progress = PLAYERS.computeIfAbsent(player.getUuid(), ignored -> new StoryProgress(player.getBlockPos()));
            if (!progress.introShown) {
                player.sendMessage(Text.literal("§6Незнакомец: §f«Привет, путник. Хочешь пройти мои испытания? Докажи, что ты способен выжить. Для начала построй себе убежище — поставь кровать и сундук.»"), false);
                progress.introShown = true;
            }
            progress.ticks++;

            if (progress.ticks % 40 == 0) {
                player.sendMessage(Text.literal("§c[THE HUNTER] §f" + progress.objective()), true);
            }

            ServerWorld world = server.getOverworld();
            switch (progress.stage) {
                case 0 -> {
                    if (hasBedNearby(world, player.getBlockPos(), 10)
                            && hasBlockNearby(world, player.getBlockPos(), Blocks.CHEST, 10)) {
                        progress.stage = 1;
                        player.sendMessage(Text.literal("§6Незнакомец: §f«Первое испытание начинается. Переживи ночь — и получишь следующее.»"), false);
                    }
                }
                case 1 -> {
                    long time = world.getTimeOfDay() % 24000L;
                    if (!progress.hunterSpawned && time >= 13000L) {
                        MobEntity hunter = EntityType.HUSK.create(world, SpawnReason.EVENT);
                        if (hunter != null) {
                            BlockPos spawn = player.getBlockPos().add(16, 0, 16);
                            hunter.refreshPositionAndAngles(spawn, 0.0F, 0.0F);
                            hunter.setCustomName(Text.literal("ОХОТНИК"));
                            hunter.setCustomNameVisible(true);
                            hunter.setPersistent();
                            world.spawnEntity(hunter);
                            world.playSound(null, spawn, SoundEvents.ENTITY_WARDEN_ROAR, SoundCategory.HOSTILE, 1.2F, 0.7F);
                            progress.hunterUuid = hunter.getUuid();
                            progress.hunterSpawned = true;
                            player.sendMessage(Text.literal("§4ОХОТНИК НАЧАЛ ОХОТУ. ПЕРЕЖИВИ НОЧЬ!"), false);
                        }
                    }
                    if (player.isSleeping()) {
                        progress.sleptDuringHunt = true;
                    }
                    if (progress.sleptDuringHunt && !player.isSleeping()) {
                        if (progress.hunterUuid != null) {
                            var hunter = world.getEntity(progress.hunterUuid);
                            if (hunter != null) hunter.discard();
                        }
                        progress.stage = 2;
                        progress.startPos = player.getBlockPos();
                        progress.hunterSpawned = false;
                        progress.hunterUuid = null;
                        progress.sleptDuringHunt = false;
                        player.sendMessage(Text.literal("§aТы пережил ночь и смог поспать. Но Охотник ещё вернётся..."), false);
                    }
                }
                case 2 -> {
                    if (player.getBlockPos().getSquaredDistance(progress.startPos) >= 64L * 64L) {
                        progress.stage = 3;
                        progress.hunterSpawned = false;
                        player.sendMessage(Text.literal("§4ОХОТНИК ВЕРНУЛСЯ. ЭТО ФИНАЛЬНАЯ БИТВА!"), false);
                    }
                }
                case 3 -> {
                    if (!progress.hunterSpawned) {
                        MobEntity hunter = EntityType.HUSK.create(world, SpawnReason.EVENT);
                        if (hunter != null) {
                            BlockPos spawn = player.getBlockPos().add(-16, 0, -16);
                            hunter.refreshPositionAndAngles(spawn, 0.0F, 0.0F);
                            hunter.setCustomName(Text.literal("ОХОТНИК — ПОСЛЕДНЯЯ ФОРМА"));
                            hunter.setCustomNameVisible(true);
                            hunter.setPersistent();
                            world.spawnEntity(hunter);
                            world.playSound(null, spawn, SoundEvents.ENTITY_WARDEN_ROAR, SoundCategory.HOSTILE, 1.5F, 0.55F);
                            progress.hunterUuid = hunter.getUuid();
                            progress.hunterSpawned = true;
                        }
                    } else if (!hasEntity(world, progress.hunterUuid)) {
                        progress.stage = 4;
                        player.sendMessage(Text.literal("§6КОНЕЦ"), false);
                        player.sendMessage(Text.literal("§eТы победил Охотника. История завершена."), false);
                    }
                }
                case 4 -> {
                    // Story completed. The ending remains displayed.
                }
                default -> progress.stage = 0;
            }
        }
    }

    private static boolean hasBedNearby(ServerWorld world, BlockPos center, int radius) {
        BlockPos min = center.add(-radius, -4, -radius);
        BlockPos max = center.add(radius, 4, radius);
        for (BlockPos pos : BlockPos.iterate(min, max)) {
            if (world.getBlockState(pos).getBlock() instanceof BedBlock) return true;
        }
        return false;
    }

    private static boolean hasBlockNearby(ServerWorld world, BlockPos center, net.minecraft.block.Block block, int radius) {
        BlockPos min = center.add(-radius, -4, -radius);
        BlockPos max = center.add(radius, 4, radius);
        for (BlockPos pos : BlockPos.iterate(min, max)) {
            BlockState state = world.getBlockState(pos);
            if (state.isOf(block)) return true;
        }
        return false;
    }

    private static boolean hasEntity(ServerWorld world, UUID uuid) {
        if (uuid == null) return false;
        return world.getEntity(uuid) != null;
    }

    private static final class StoryProgress {
        private int stage = 0;
        private long ticks = 0;
        private BlockPos startPos;
        private UUID hunterUuid;
        private boolean hunterSpawned = false;
        private boolean sleptDuringHunt = false;
        private boolean introShown = false;

        private StoryProgress(BlockPos startPos) {
            this.startPos = startPos;
        }

        private String objective() {
            return switch (stage) {
                case 0 -> "Цель: прими испытания Незнакомца — построй убежище, поставь кровать и сундук.";
                case 1 -> "Цель: дождись ночи и поспи до утра. Охотник уже рядом...";
                case 2 -> "Цель: отойди подальше от убежища и найди безопасное место.";
                case 3 -> "Цель: одолей Охотника в последней битве.";
                case 4 -> "КОНЕЦ — ты прошёл The Hunter.";
                default -> "Цель: выживи.";
            };
        }
    }
}
