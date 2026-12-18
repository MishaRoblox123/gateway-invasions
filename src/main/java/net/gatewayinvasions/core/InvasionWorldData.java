package net.gatewayinvasions.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;

/**
 * World-persisted state for the invasion cycle, stored in the overworld's
 * {@link DimensionDataStorage} so it survives server restarts.
 *
 * <p>Tracks:
 * <ul>
 *   <li>how many in-game days each player has spent in the world since their last portal</li>
 *   <li>the last overworld day the daily pass has processed</li>
 *   <li>portals scheduled to open (after the warning delay)</li>
 *   <li>currently open invasion portals (for markers)</li>
 * </ul>
 */
public class InvasionWorldData extends SavedData {

    private static final String DATA_NAME = "gatewayinvasions_state";

    private final Map<UUID, Integer> survivedDays = new HashMap<>();
    private final Map<UUID, Integer> totalDays = new HashMap<>();
    private long lastProcessedDay = -1L;
    private final List<PendingPortal> pendingPortals = new ArrayList<>();
    private final List<ActivePortal> activePortals = new ArrayList<>();

    public static InvasionWorldData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
            new SavedData.Factory<>(InvasionWorldData::new, InvasionWorldData::load, null), DATA_NAME);
    }

    public long getLastProcessedDay() {
        return this.lastProcessedDay;
    }

    public void setLastProcessedDay(long day) {
        this.lastProcessedDay = day;
        this.setDirty();
    }

    /** Increments the day counter for a player and returns the new value. */
    public int bumpDays(UUID playerId) {
        int value = this.survivedDays.merge(playerId, 1, Integer::sum);
        this.setDirty();
        return value;
    }

    public int getDays(UUID playerId) {
        return this.survivedDays.getOrDefault(playerId, 0);
    }

    public void resetDays(UUID playerId) {
        this.survivedDays.put(playerId, 0);
        this.setDirty();
    }

    /**
     * Increments the never-reset total survived-days counter (drives difficulty tiers
     * and the day at which invasions stop) and returns the new value.
     */
    public int bumpTotalDays(UUID playerId) {
        int value = this.totalDays.merge(playerId, 1, Integer::sum);
        this.setDirty();
        return value;
    }

    public int getTotalDays(UUID playerId) {
        return this.totalDays.getOrDefault(playerId, 0);
    }

    public void addPending(PendingPortal portal) {
        this.pendingPortals.add(portal);
        this.setDirty();
    }

    public List<PendingPortal> getPending() {
        return this.pendingPortals;
    }

    public void removePending(PendingPortal portal) {
        this.pendingPortals.remove(portal);
        this.setDirty();
    }

    public void addActive(ActivePortal portal) {
        this.activePortals.add(portal);
        this.setDirty();
    }

    public List<ActivePortal> getActive() {
        return this.activePortals;
    }

    /**
     * Removes tracked portals near the given position and returns them (the caller
     * needs the platform blocks to evaporate temporary platforms).
     */
    public List<ActivePortal> removeActiveNear(ResourceKey<Level> dim, BlockPos pos, double radiusSq) {
        List<ActivePortal> removed = new ArrayList<>();
        this.activePortals.removeIf(p -> {
            if (p.dim().equals(dim) && p.pos().distSqr(pos) <= radiusSq) {
                removed.add(p);
                return true;
            }
            return false;
        });
        this.setDirty();
        return removed;
    }

    public void save() {
        this.setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
        tag.putLong("LastProcessedDay", this.lastProcessedDay);

        ListTag days = new ListTag();
        this.survivedDays.forEach((id, count) -> {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("Id", id);
            entry.putInt("Days", count);
            days.add(entry);
        });
        tag.put("SurvivedDays", days);

        ListTag totals = new ListTag();
        this.totalDays.forEach((id, count) -> {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("Id", id);
            entry.putInt("Days", count);
            totals.add(entry);
        });
        tag.put("TotalDays", totals);

        ListTag pending = new ListTag();
        for (PendingPortal p : this.pendingPortals) {
            CompoundTag entry = new CompoundTag();
            entry.putString("Dim", p.dim().location().toString());
            entry.putLong("Pos", p.pos().asLong());
            entry.putLong("OpenAt", p.openAtTick());
            ListTag players = new ListTag();
            p.playerIds().forEach(id -> players.add(StringTag.valueOf(id.toString())));
            entry.put("Players", players);
            entry.putBoolean("Reminder", p.sentReminder());
            entry.putBoolean("NeedsPlatform", p.needsPlatform());
            pending.add(entry);
        }
        tag.put("PendingPortals", pending);

        ListTag active = new ListTag();
        for (ActivePortal p : this.activePortals) {
            CompoundTag entry = new CompoundTag();
            entry.putString("Dim", p.dim().location().toString());
            entry.putLong("Pos", p.pos().asLong());
            entry.putLong("LastReminder", p.lastReminderAt());
            entry.putLongArray("Platform", p.platform());
            active.add(entry);
        }
        tag.put("ActivePortals", active);

        return tag;
    }

    public static InvasionWorldData load(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
        InvasionWorldData data = new InvasionWorldData();
        data.lastProcessedDay = tag.contains("LastProcessedDay") ? tag.getLong("LastProcessedDay") : -1L;

        ListTag days = tag.getList("SurvivedDays", Tag.TAG_COMPOUND);
        for (int i = 0; i < days.size(); i++) {
            CompoundTag entry = days.getCompound(i);
            data.survivedDays.put(entry.getUUID("Id"), entry.getInt("Days"));
        }

        ListTag totals = tag.getList("TotalDays", Tag.TAG_COMPOUND);
        for (int i = 0; i < totals.size(); i++) {
            CompoundTag entry = totals.getCompound(i);
            data.totalDays.put(entry.getUUID("Id"), entry.getInt("Days"));
        }

        ListTag pending = tag.getList("PendingPortals", Tag.TAG_COMPOUND);
        for (int i = 0; i < pending.size(); i++) {
            CompoundTag entry = pending.getCompound(i);
            List<UUID> players = new ArrayList<>();
            ListTag playerTags = entry.getList("Players", Tag.TAG_STRING);
            for (int j = 0; j < playerTags.size(); j++) {
                players.add(UUID.fromString(playerTags.getString(j)));
            }
            data.pendingPortals.add(new PendingPortal(
                ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(entry.getString("Dim"))),
                BlockPos.of(entry.getLong("Pos")),
                entry.getLong("OpenAt"),
                players,
                entry.getBoolean("Reminder"),
                entry.getBoolean("NeedsPlatform")));
        }

        ListTag active = tag.getList("ActivePortals", Tag.TAG_COMPOUND);
        for (int i = 0; i < active.size(); i++) {
            CompoundTag entry = active.getCompound(i);
            data.activePortals.add(new ActivePortal(
                ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(entry.getString("Dim"))),
                BlockPos.of(entry.getLong("Pos")),
                entry.getLong("LastReminder"),
                entry.getLongArray("Platform")));
        }

        return data;
    }
}
