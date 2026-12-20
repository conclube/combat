package com.example.combat.session;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Transformation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Spawns per-player glowing {@link BlockDisplay} outline segments tracing the 3D perimeter
 * contour of the walkable floor within a combatant's allowed turn-movement area, plus an
 * orange glowing marker at the turn-start origin block.
 */
public final class MovementAreaHighlighter {

    private static final BlockData OUTLINE_BLOCK_DATA = Material.LIME_CONCRETE.createBlockData();
    private static final Color OUTLINE_GLOW_COLOR = Color.fromRGB(0x55FF55);
    private static final BlockData ORIGIN_BLOCK_DATA = Material.ORANGE_CONCRETE.createBlockData();
    private static final Color ORIGIN_GLOW_COLOR = Color.fromRGB(0xFF8800);
    private static final Display.Brightness FULL_BRIGHT = new Display.Brightness(15, 15);
    private static final double LINE_THICKNESS = 0.12;
    private static final double HALF_THICKNESS = LINE_THICKNESS * 0.5;
    private static final double LINE_HEIGHT = 0.08;
    private static final double Y_EPSILON = 0.005;
    private static final double WATER_SURFACE_OFFSET = 0.88;
    private static final double HEIGHT_TOLERANCE = 1e-3;
    private static final float VIEW_RANGE = 4.0f;

    private final JavaPlugin plugin;
    private final Map<UUID, ActiveHighlight> activeHighlights = new HashMap<>();

    public MovementAreaHighlighter(@NotNull JavaPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Ensures the continuous glowing floor outline around {@code turnStart} is displayed for {@code viewer}.
     *
     * @return {@code true} if a new highlight was spawned; {@code false} if already active and valid
     */
    public boolean show(
        @NotNull CombatSession session,
        @NotNull Player viewer,
        @NotNull Location turnStart,
        int limitBlocks
    ) {
        World world = turnStart.getWorld();
        if (world == null || limitBlocks <= 0 || !viewer.isOnline() || !world.equals(viewer.getWorld())) {
            return false;
        }

        UUID playerId = viewer.getUniqueId();
        int turnNumber = session.turnNumber();
        int startX = turnStart.getBlockX();
        int startY = turnStart.getBlockY();
        int startZ = turnStart.getBlockZ();

        ActiveHighlight existing = activeHighlights.get(playerId);
        if (existing != null
            && existing.session() == session
            && existing.turnNumber() == turnNumber
            && existing.startX() == startX
            && existing.startY() == startY
            && existing.startZ() == startZ
            && existing.limitBlocks() == limitBlocks
            && areDisplaysValid(existing.displays())) {
            return false;
        }

        clear(playerId);

        int side = limitBlocks * 2 + 1;
        int originX = startX - limitBlocks;
        int originZ = startZ - limitBlocks;
        FloorCell[][] grid = new FloorCell[side][side];
        boolean foundAnyFloor = false;

        for (int ix = 0; ix < side; ix++) {
            int bx = originX + ix;
            for (int iz = 0; iz < side; iz++) {
                int bz = originZ + iz;
                if (!world.isChunkLoaded(bx >> 4, bz >> 4)) {
                    continue;
                }
                FloorCell cell = findWalkableFloorCell(world, bx, bz, startY, limitBlocks);
                if (cell != null) {
                    grid[ix][iz] = cell;
                    foundAnyFloor = true;
                }
            }
        }

        List<BlockDisplay> spawned = new ArrayList<>();
        if (foundAnyFloor) {
            buildConnectedPerimeter(world, viewer, grid, side, originX, originZ, spawned);
        } else {
            // Fallback when starting mid-air with no floor inside the cube: outline the square at startY
            double minX = originX;
            double maxX = originX + side;
            double minZ = originZ;
            double maxZ = originZ + side;
            double minY = startY + Y_EPSILON;
            double maxY = minY + LINE_HEIGHT;
            spawnBar(world, viewer, minX - HALF_THICKNESS, minY, minZ - HALF_THICKNESS, maxX + HALF_THICKNESS, maxY, minZ + HALF_THICKNESS, OUTLINE_BLOCK_DATA, OUTLINE_GLOW_COLOR, spawned);
            spawnBar(world, viewer, minX - HALF_THICKNESS, minY, maxZ - HALF_THICKNESS, maxX + HALF_THICKNESS, maxY, maxZ + HALF_THICKNESS, OUTLINE_BLOCK_DATA, OUTLINE_GLOW_COLOR, spawned);
            spawnBar(world, viewer, minX - HALF_THICKNESS, minY, minZ - HALF_THICKNESS, minX + HALF_THICKNESS, maxY, maxZ + HALF_THICKNESS, OUTLINE_BLOCK_DATA, OUTLINE_GLOW_COLOR, spawned);
            spawnBar(world, viewer, maxX - HALF_THICKNESS, minY, minZ - HALF_THICKNESS, maxX + HALF_THICKNESS, maxY, maxZ + HALF_THICKNESS, OUTLINE_BLOCK_DATA, OUTLINE_GLOW_COLOR, spawned);
        }

        // Outline the turn-start origin block in orange so the original position remains clearly visible
        FloorCell originCell = grid[limitBlocks][limitBlocks];
        double originTopY = originCell != null ? originCell.topY() : startY;
        emitOriginMarker(world, viewer, startX, originTopY, startZ, spawned);

        activeHighlights.put(
            playerId,
            new ActiveHighlight(session, turnNumber, startX, startY, startZ, limitBlocks, spawned)
        );
        return true;
    }

    public boolean isHighlighted(@NotNull UUID playerId) {
        return activeHighlights.containsKey(playerId);
    }

    public boolean clear(@NotNull UUID playerId) {
        ActiveHighlight removed = activeHighlights.remove(playerId);
        if (removed == null) {
            return false;
        }
        removeDisplays(removed.displays());
        return true;
    }

    public void clearForSession(@NotNull CombatSession session) {
        Iterator<Map.Entry<UUID, ActiveHighlight>> iterator = activeHighlights.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, ActiveHighlight> entry = iterator.next();
            if (entry.getValue().session() == session) {
                removeDisplays(entry.getValue().displays());
                iterator.remove();
            }
        }
    }

    public void clearAll() {
        for (ActiveHighlight highlight : activeHighlights.values()) {
            removeDisplays(highlight.displays());
        }
        activeHighlights.clear();
    }

    /**
     * Builds a topologically watertight 3D perimeter around {@code grid}:
     * <ul>
     *     <li>Every horizontal (X) and Z-axis boundary edge is centered directly on its exact grid line
     *     {@code [v - t/2, v + t/2]} and extends by {@code ±t/2} at its endpoints so corners meet cleanly.</li>
     *     <li>Collinear boundary edges at the same elevation are merged into single continuous bars.</li>
     *     <li>At every grid vertex where incident boundary edges meet at different elevations (collinear steps,
     *     convex/concave corners, or saddle vertices), a vertical connector pillar spans {@code [minY, maxY]}.</li>
     * </ul>
     */
    private void buildConnectedPerimeter(
        @NotNull World world,
        @NotNull Player viewer,
        @NotNull FloorCell[][] grid,
        int side,
        int originX,
        int originZ,
        @NotNull List<BlockDisplay> out
    ) {
        // horizEdgeY[ix][vz]: elevation of horizontal boundary edge between (ix, vz-1) and (ix, vz), or NaN if none
        double[][] horizEdgeY = new double[side][side + 1];
        for (int ix = 0; ix < side; ix++) {
            for (int vz = 0; vz <= side; vz++) {
                FloorCell north = vz > 0 ? grid[ix][vz - 1] : null;
                FloorCell south = vz < side ? grid[ix][vz] : null;
                if ((north == null) != (south == null)) {
                    horizEdgeY[ix][vz] = north != null ? north.topY() : south.topY();
                } else {
                    horizEdgeY[ix][vz] = Double.NaN;
                }
            }
        }

        // vertEdgeY[vx][iz]: elevation of Z-axis boundary edge between (vx-1, iz) and (vx, iz), or NaN if none
        double[][] vertEdgeY = new double[side + 1][side];
        for (int vx = 0; vx <= side; vx++) {
            for (int iz = 0; iz < side; iz++) {
                FloorCell west = vx > 0 ? grid[vx - 1][iz] : null;
                FloorCell east = vx < side ? grid[vx][iz] : null;
                if ((west == null) != (east == null)) {
                    vertEdgeY[vx][iz] = west != null ? west.topY() : east.topY();
                } else {
                    vertEdgeY[vx][iz] = Double.NaN;
                }
            }
        }

        // Emit run-length merged horizontal (X) perimeter bars centered on Z = originZ + vz
        for (int vz = 0; vz <= side; vz++) {
            double z = originZ + vz;
            int ix = 0;
            while (ix < side) {
                double y = horizEdgeY[ix][vz];
                if (Double.isNaN(y)) {
                    ix++;
                    continue;
                }
                int runStart = ix;
                while (ix + 1 < side
                    && !Double.isNaN(horizEdgeY[ix + 1][vz])
                    && Math.abs(horizEdgeY[ix + 1][vz] - y) < HEIGHT_TOLERANCE) {
                    ix++;
                }
                double minX = originX + runStart - HALF_THICKNESS;
                double maxX = originX + ix + 1.0 + HALF_THICKNESS;
                double minY = y + Y_EPSILON;
                spawnBar(
                    world, viewer,
                    minX, minY, z - HALF_THICKNESS,
                    maxX, minY + LINE_HEIGHT, z + HALF_THICKNESS,
                    OUTLINE_BLOCK_DATA, OUTLINE_GLOW_COLOR, out
                );
                ix++;
            }
        }

        // Emit run-length merged Z-axis perimeter bars centered on X = originX + vx
        for (int vx = 0; vx <= side; vx++) {
            double x = originX + vx;
            int iz = 0;
            while (iz < side) {
                double y = vertEdgeY[vx][iz];
                if (Double.isNaN(y)) {
                    iz++;
                    continue;
                }
                int runStart = iz;
                while (iz + 1 < side
                    && !Double.isNaN(vertEdgeY[vx][iz + 1])
                    && Math.abs(vertEdgeY[vx][iz + 1] - y) < HEIGHT_TOLERANCE) {
                    iz++;
                }
                double minZ = originZ + runStart - HALF_THICKNESS;
                double maxZ = originZ + iz + 1.0 + HALF_THICKNESS;
                double minY = y + Y_EPSILON;
                spawnBar(
                    world, viewer,
                    x - HALF_THICKNESS, minY, minZ,
                    x + HALF_THICKNESS, minY + LINE_HEIGHT, maxZ,
                    OUTLINE_BLOCK_DATA, OUTLINE_GLOW_COLOR, out
                );
                iz++;
            }
        }

        // Connect EVERY grid vertex where incident boundary edges meet at different elevations
        for (int vx = 0; vx <= side; vx++) {
            double x = originX + vx;
            for (int vz = 0; vz <= side; vz++) {
                double minY = Double.POSITIVE_INFINITY;
                double maxY = Double.NEGATIVE_INFINITY;
                int incidentCount = 0;

                if (vx > 0 && !Double.isNaN(horizEdgeY[vx - 1][vz])) {
                    double y = horizEdgeY[vx - 1][vz];
                    minY = Math.min(minY, y);
                    maxY = Math.max(maxY, y);
                    incidentCount++;
                }
                if (vx < side && !Double.isNaN(horizEdgeY[vx][vz])) {
                    double y = horizEdgeY[vx][vz];
                    minY = Math.min(minY, y);
                    maxY = Math.max(maxY, y);
                    incidentCount++;
                }
                if (vz > 0 && !Double.isNaN(vertEdgeY[vx][vz - 1])) {
                    double y = vertEdgeY[vx][vz - 1];
                    minY = Math.min(minY, y);
                    maxY = Math.max(maxY, y);
                    incidentCount++;
                }
                if (vz < side && !Double.isNaN(vertEdgeY[vx][vz])) {
                    double y = vertEdgeY[vx][vz];
                    minY = Math.min(minY, y);
                    maxY = Math.max(maxY, y);
                    incidentCount++;
                }

                if (incidentCount >= 2 && (maxY - minY) >= HEIGHT_TOLERANCE) {
                    double z = originZ + vz;
                    spawnBar(
                        world, viewer,
                        x - HALF_THICKNESS, minY + Y_EPSILON, z - HALF_THICKNESS,
                        x + HALF_THICKNESS, maxY + Y_EPSILON + LINE_HEIGHT, z + HALF_THICKNESS,
                        OUTLINE_BLOCK_DATA, OUTLINE_GLOW_COLOR, out
                    );
                }
            }
        }
    }

    private void emitOriginMarker(
        @NotNull World world,
        @NotNull Player viewer,
        int startX,
        double originTopY,
        int startZ,
        @NotNull List<BlockDisplay> out
    ) {
        double minY = originTopY + Y_EPSILON;
        double maxY = minY + LINE_HEIGHT;
        double minX = startX;
        double maxX = startX + 1.0;
        double minZ = startZ;
        double maxZ = startZ + 1.0;

        spawnBar(world, viewer, minX, minY, minZ, maxX, maxY, minZ + LINE_THICKNESS, ORIGIN_BLOCK_DATA, ORIGIN_GLOW_COLOR, out);
        spawnBar(world, viewer, minX, minY, maxZ - LINE_THICKNESS, maxX, maxY, maxZ, ORIGIN_BLOCK_DATA, ORIGIN_GLOW_COLOR, out);
        spawnBar(world, viewer, minX, minY, minZ + LINE_THICKNESS, minX + LINE_THICKNESS, maxY, maxZ - LINE_THICKNESS, ORIGIN_BLOCK_DATA, ORIGIN_GLOW_COLOR, out);
        spawnBar(world, viewer, maxX - LINE_THICKNESS, minY, minZ + LINE_THICKNESS, maxX, maxY, maxZ - LINE_THICKNESS, ORIGIN_BLOCK_DATA, ORIGIN_GLOW_COLOR, out);
    }

    private void spawnBar(
        @NotNull World world,
        @NotNull Player viewer,
        double minX,
        double minY,
        double minZ,
        double maxX,
        double maxY,
        double maxZ,
        @NotNull BlockData blockData,
        @NotNull Color glowColor,
        @NotNull List<BlockDisplay> out
    ) {
        double sizeX = maxX - minX;
        double sizeY = maxY - minY;
        double sizeZ = maxZ - minZ;
        if (sizeX <= 0.0 || sizeY <= 0.0 || sizeZ <= 0.0) {
            return;
        }

        double midX = (minX + maxX) * 0.5;
        double midZ = (minZ + maxZ) * 0.5;
        Location spawnLoc = new Location(world, midX, minY, midZ);
        Transformation transformation = new Transformation(
            new Vector3f((float) (-sizeX * 0.5), 0.0f, (float) (-sizeZ * 0.5)),
            new AxisAngle4f(0.0f, 0.0f, 0.0f, 1.0f),
            new Vector3f((float) sizeX, (float) sizeY, (float) sizeZ),
            new AxisAngle4f(0.0f, 0.0f, 0.0f, 1.0f)
        );

        BlockDisplay display = world.spawn(spawnLoc, BlockDisplay.class, entity -> {
            entity.setBlock(blockData);
            entity.setPersistent(false);
            entity.setVisibleByDefault(false);
            entity.setGlowing(true);
            entity.setGlowColorOverride(glowColor);
            entity.setBrightness(FULL_BRIGHT);
            entity.setShadowRadius(0.0f);
            entity.setShadowStrength(0.0f);
            entity.setDisplayWidth(0.0f);
            entity.setDisplayHeight(0.0f);
            entity.setViewRange(VIEW_RANGE);
            entity.setTransformation(transformation);
        });
        viewer.showEntity(plugin, display);
        out.add(display);
    }

    private static @Nullable FloorCell findWalkableFloorCell(
        @NotNull World world,
        int bx,
        int bz,
        int startY,
        int limitBlocks
    ) {
        int minStandingY = Math.max(world.getMinHeight() + 1, startY - limitBlocks);
        int maxStandingY = Math.min(world.getMaxHeight() - 2, startY + limitBlocks);

        Block bestTwoHigh = null;
        int bestTwoHighDist = Integer.MAX_VALUE;
        Block bestOneHigh = null;
        int bestOneHighDist = Integer.MAX_VALUE;
        Block bestWaterSurface = null;
        int bestWaterDist = Integer.MAX_VALUE;

        for (int standingY = minStandingY; standingY <= maxStandingY; standingY++) {
            Block floor = world.getBlockAt(bx, standingY - 1, bz);
            Block feet = world.getBlockAt(bx, standingY, bz);
            int dist = Math.abs(standingY - startY);

            if (isSolidFloor(floor) && feet.isPassable() && !feet.isLiquid()) {
                Block head = world.getBlockAt(bx, standingY + 1, bz);
                if (head.isPassable() && !head.isLiquid()) {
                    if (dist < bestTwoHighDist) {
                        bestTwoHighDist = dist;
                        bestTwoHigh = floor;
                    }
                } else if (dist < bestOneHighDist) {
                    bestOneHighDist = dist;
                    bestOneHigh = floor;
                }
            } else if (floor.getType() == Material.WATER && feet.isPassable() && !feet.isLiquid()) {
                if (dist < bestWaterDist) {
                    bestWaterDist = dist;
                    bestWaterSurface = floor;
                }
            }
        }

        Block chosenSolid = bestTwoHigh != null ? bestTwoHigh : bestOneHigh;
        if (chosenSolid != null) {
            BoundingBox box = chosenSolid.getBoundingBox();
            double topY = box.getMaxY() > chosenSolid.getY() ? box.getMaxY() : chosenSolid.getY() + 1.0;
            return new FloorCell(topY);
        }
        if (bestWaterSurface != null) {
            return new FloorCell(bestWaterSurface.getY() + WATER_SURFACE_OFFSET);
        }
        return null;
    }

    private static boolean isSolidFloor(@NotNull Block block) {
        return !block.getType().isAir() && !block.isLiquid() && !block.isPassable();
    }

    private static boolean areDisplaysValid(@NotNull List<BlockDisplay> displays) {
        if (displays.isEmpty()) {
            return false;
        }
        for (BlockDisplay display : displays) {
            if (!display.isValid()) {
                return false;
            }
        }
        return true;
    }

    private static void removeDisplays(@NotNull List<BlockDisplay> displays) {
        for (BlockDisplay display : displays) {
            if (display.isValid()) {
                display.remove();
            }
        }
    }

    private record FloorCell(double topY) {
    }

    private record ActiveHighlight(
        @NotNull CombatSession session,
        int turnNumber,
        int startX,
        int startY,
        int startZ,
        int limitBlocks,
        @NotNull List<BlockDisplay> displays
    ) {
    }
}
