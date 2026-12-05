package dev.minebending.gametest;

import com.mojang.datafixers.util.Pair;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.JigsawBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.pools.EmptyPoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.AABB;

/** Air temple world-gen data: templates load, jigsaws connect, registries contain everything. */
public class StructureGameTests {
    private static final String[] PIECES = {"core", "underside", "bridge", "islet_shrine", "islet_tower"};
    private static final String[] POOLS = {"core", "undersides", "bridges", "islets"};

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("minebending", path);
    }

    private static void check(GameTestHelper h, boolean condition, String message) {
        if (!condition) throw h.assertionException(Component.literal(message));
    }

    @GameTest
    public void airTempleTemplatesLoad(GameTestHelper h) {
        StructureTemplateManager manager = h.getLevel().getStructureManager();
        StructurePlaceSettings settings = new StructurePlaceSettings();
        int chests = 0;
        for (String piece : PIECES) {
            Optional<StructureTemplate> template = manager.get(id("air_temple/" + piece));
            check(h, template.isPresent(), "missing structure template minebending:air_temple/" + piece);
            Vec3i size = template.get().getSize();
            check(h, size.getX() > 0 && size.getY() > 0 && size.getZ() > 0
                    && size.getX() <= 48 && size.getY() <= 48 && size.getZ() <= 48, piece + " has a bad size " + size);
            chests += template.get().filterBlocks(BlockPos.ZERO, settings, Blocks.CHEST).size();
        }
        check(h, chests >= 8, "expected loot chests in the temple pieces, found " + chests);
        StructureTemplate core = manager.get(id("air_temple/core")).orElseThrow();
        check(h, core.filterBlocks(BlockPos.ZERO, settings, Blocks.JIGSAW).size() == 5, "core needs 4 gate + 1 underside jigsaws");
        check(h, core.filterBlocks(BlockPos.ZERO, settings, Blocks.PRISMARINE_BRICK_STAIRS).size() > 100, "core roofs missing");
        StructureTemplate underside = manager.get(id("air_temple/underside")).orElseThrow();
        check(h, !underside.filterBlocks(BlockPos.ZERO, settings, Blocks.BELL).isEmpty(), "underside temple bell missing");
        check(h, underside.filterBlocks(BlockPos.ZERO, settings,
                BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace("waxed_oxidized_cut_copper_stairs"))).size() > 50,
                "hanging tower roofs missing");
        h.succeed();
    }

    @GameTest
    public void airTempleIsRegistered(GameTestHelper h) {
        RegistryAccess access = h.getLevel().registryAccess();
        check(h, access.lookupOrThrow(Registries.STRUCTURE).containsKey(id("air_temple")), "structure minebending:air_temple not registered");
        check(h, access.lookupOrThrow(Registries.STRUCTURE_SET).containsKey(id("air_temples")), "structure set minebending:air_temples not registered");
        check(h, access.lookupOrThrow(Registries.PROCESSOR_LIST).containsKey(id("air_temple_weathering")), "processor list missing");
        Registry<StructureTemplatePool> pools = access.lookupOrThrow(Registries.TEMPLATE_POOL);
        for (String pool : POOLS) {
            check(h, pools.containsKey(id("air_temple/" + pool)), "template pool minebending:air_temple/" + pool + " missing");
        }
        LootTable loot = h.getLevel().getServer().reloadableRegistries()
                .getLootTable(ResourceKey.create(Registries.LOOT_TABLE, id("chests/air_temple")));
        check(h, loot != LootTable.EMPTY, "loot table minebending:chests/air_temple missing or invalid");
        h.succeed();
    }

    /** Walks the pool graph from the start pool: every jigsaw that points to a pool must find a matching jigsaw there. */
    @GameTest
    public void airTempleJigsawsConnect(GameTestHelper h) {
        StructureTemplateManager manager = h.getLevel().getStructureManager();
        Registry<StructureTemplatePool> pools = h.getLevel().registryAccess().lookupOrThrow(Registries.TEMPLATE_POOL);
        RandomSource random = RandomSource.create(1);
        Identifier empty = Identifier.withDefaultNamespace("empty");
        Deque<Identifier> todo = new ArrayDeque<>();
        Set<Identifier> seen = new HashSet<>();
        todo.add(id("air_temple/core"));
        int links = 0;
        while (!todo.isEmpty()) {
            Identifier poolId = todo.poll();
            if (!seen.add(poolId)) continue;
            StructureTemplatePool pool = pools.getValue(poolId);
            check(h, pool != null, "pool " + poolId + " missing");
            for (Pair<StructurePoolElement, Integer> entry : pool.getTemplates()) {
                StructurePoolElement element = entry.getFirst();
                if (element == EmptyPoolElement.INSTANCE) continue;
                for (StructureTemplate.JigsawBlockInfo source : element.getShuffledJigsawBlocks(manager, BlockPos.ZERO, Rotation.NONE, random)) {
                    Identifier targetPool = source.pool().identifier();
                    if (targetPool.equals(empty)) continue;
                    StructureTemplatePool target = pools.getValue(targetPool);
                    check(h, target != null, element + " points to missing pool " + targetPool);
                    for (Pair<StructurePoolElement, Integer> candidate : target.getTemplates()) {
                        if (candidate.getFirst() == EmptyPoolElement.INSTANCE) continue;
                        boolean matched = false;
                        for (Rotation rotation : Rotation.values()) {
                            for (StructureTemplate.JigsawBlockInfo other : candidate.getFirst().getShuffledJigsawBlocks(manager, BlockPos.ZERO, rotation, random)) {
                                matched |= JigsawBlock.canAttach(source, other);
                            }
                        }
                        check(h, matched, "no jigsaw in " + candidate.getFirst() + " accepts " + source.target() + " from " + poolId);
                    }
                    links++;
                    todo.add(targetPool);
                }
            }
        }
        check(h, links >= 6, "expected at least 6 jigsaw links, found " + links);
        h.succeed();
    }

    /** The game test framework places the bridge template through the structure manager. */
    @GameTest(structure = "minebending:air_temple/bridge")
    public void airTempleBridgePlaces(GameTestHelper h) {
        AABB box = h.getBounds();
        int jigsaws = 0, lanterns = 0, deck = 0, fences = 0;
        for (BlockPos pos : BlockPos.betweenClosed(
                (int) Math.floor(box.minX), (int) Math.floor(box.minY), (int) Math.floor(box.minZ),
                (int) Math.ceil(box.maxX) - 1, (int) Math.ceil(box.maxY) - 1, (int) Math.ceil(box.maxZ) - 1)) {
            BlockState state = h.getLevel().getBlockState(pos);
            if (state.is(Blocks.JIGSAW)) jigsaws++;
            else if (state.is(Blocks.LANTERN)) lanterns++;
            else if (state.is(Blocks.CALCITE) || state.is(Blocks.SMOOTH_QUARTZ)) deck++;
            else if (state.is(Blocks.ACACIA_FENCE)) fences++;
        }
        check(h, jigsaws >= 2, "bridge jigsaws missing: " + jigsaws);
        check(h, lanterns >= 6, "bridge lanterns missing: " + lanterns);
        check(h, deck >= 30, "bridge deck missing: " + deck);
        check(h, fences >= 16, "bridge railings missing: " + fences);
        h.succeed();
    }
}
