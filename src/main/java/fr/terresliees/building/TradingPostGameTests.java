package fr.terresliees.building;

import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.ldtteam.structurize.blueprints.v1.BlueprintUtil;
import com.ldtteam.structurize.storage.StructurePackMeta;
import com.ldtteam.structurize.storage.StructurePacks;
import com.ldtteam.structurize.util.BlockInfo;
import com.minecolonies.api.tileentities.MinecoloniesTileEntities;
import fr.terresliees.TerresLiees;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import fr.terresliees.network.TradeRequestPayload;
import fr.terresliees.network.TradingPostSnapshotPayload;
import io.netty.buffer.Unpooled;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.io.IOException;
import java.util.List;
import java.io.InputStream;
import java.util.Objects;

/**
 * GameTests of the trading post (phase 2, step 11a). They assume the default config. Placing, building and
 * upgrading the hut needs a real colony and builder, so it is checked in game.
 */
@GameTestHolder(TerresLiees.MODID)
@PrefixGameTestTemplate(false)
public class TradingPostGameTests {
    private static final String EMPTY = "empty";

    private static void check(GameTestHelper helper, Object expected, Object actual, String what) {
        if (!Objects.equals(expected, actual)) {
            helper.fail(what + ": expected " + expected + ", got " + actual);
        }
    }

    @GameTest(template = EMPTY)
    public static void merchantCapacityByLevel(GameTestHelper helper) {
        int[] expected = {0, 1, 2, 4, 6, 8};
        for (int level = 0; level <= 5; level++) {
            check(helper, expected[level], TradingPostRules.merchantCapacity(level), "level " + level);
        }
        check(helper, 8, TradingPostRules.merchantCapacity(7), "beyond the list: last value");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void buildingIsRegistered(GameTestHelper helper) {
        var entry = ModBuildings.TRADING_POST.get();
        check(helper, "terresliees:tradingpost", entry.getRegistryName().toString(), "building id");
        check(helper, ModBuildings.TRADING_POST_HUT.get(), entry.getBuildingBlock(), "hut block of the building");
        check(helper, entry, ModBuildings.TRADING_POST_HUT.get().getBuildingEntry(), "building of the hut block");
        check(helper, "terresliees:blockhuttradingpost", ModBuildings.TRADING_POST_HUT.get().getRegistryName().toString(), "hut id");
        check(helper, "tradingpost", ModBuildings.TRADING_POST_HUT.get().getBlueprintName(), "blueprint name");
        check(helper, true, MinecoloniesTileEntities.BUILDING.get().isValid(ModBuildings.TRADING_POST_HUT.get().defaultBlockState()),
                "the hut can hold MineColonies' building block entity");
        helper.succeed();
    }

    /** Reads the five generated blueprints with Structurize's own reader, as the build tool does. */
    @GameTest(template = EMPTY)
    public static void blueprintsAreReadable(GameTestHelper helper) {
        for (int level = 1; level <= TradingPostRules.MAX_LEVEL; level++) {
            String name = BuildingTradingPost.SCHEMATIC_NAME + level;
            String path = "/blueprints/terresliees/terresliees/commerce/" + name + ".blueprint";
            Blueprint blueprint;
            try (InputStream stream = TradingPostGameTests.class.getResourceAsStream(path)) {
                if (stream == null) {
                    helper.fail("missing blueprint " + path);
                    return;
                }
                CompoundTag tag = NbtIo.readCompressed(stream, NbtAccounter.unlimitedHeap());
                blueprint = BlueprintUtil.readBlueprintFromNBT(tag, helper.getLevel().registryAccess());
            } catch (IOException e) {
                helper.fail("cannot read " + path + ": " + e);
                return;
            }
            if (blueprint == null) {
                helper.fail("Structurize could not read " + name);
                return;
            }
            check(helper, 3 + 2 * level, blueprint.getSizeX(), name + " width");
            BlockPos anchor = blueprint.getPrimaryBlockOffset();
            check(helper, new BlockPos(level + 1, 1, level + 1), anchor, name + " anchor");
            check(helper, ModBuildings.TRADING_POST_HUT.get(), blueprint.getBlockState(anchor).getBlock(), name + " hut at the anchor");
            BlockInfo hut = blueprint.getBlockInfoAsMap().get(anchor);
            check(helper, true, hut != null && hut.hasTileEntityData(), name + " hut data");
            if (hut != null && hut.hasTileEntityData()) {
                check(helper, level, ModBuildings.TRADING_POST_HUT.get().getLevel(hut.getTileEntityData()), name + " level read by the hut");
            }
        }
        helper.succeed();
    }

    /** The "Terres Liees" style pack is found by Structurize among the packs of the installed mods. */
    @GameTest(template = EMPTY, timeoutTicks = 400)
    public static void stylePackIsLoaded(GameTestHelper helper) {
        helper.succeedWhen(() -> {
            boolean found = false;
            for (StructurePackMeta pack : StructurePacks.getPackMetas()) {
                if (pack.getName().equals("Terres Li\u00e9es")) {
                    found = true;
                }
            }
            if (!found) {
                helper.fail("pack \"Terres Liees\" not loaded yet; packs: "
                        + StructurePacks.getPackMetas().stream().map(StructurePackMeta::getName).toList());
            }
        });
    }

    /** The trade screen data survives the trip through the network unchanged (encoded, then decoded). */
    @GameTest(template = EMPTY)
    public static void snapshotSurvivesTheNetwork(GameTestHelper helper) {
        var row = new TradingPostSnapshotPayload.Row(ResourceLocation.parse("minecraft:iron_ore"), 120, 7, 25, 7,
                List.of(8L, 8L, 9L, 9L, 9L), List.of(5L, 5L));
        var snapshot = new TradingPostSnapshotPayload(new BlockPos(10, 64, -3), "Village", 4, 12, 10, 5,
                List.of(row), Component.literal("ok"), true);
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), helper.getLevel().registryAccess());
        TradingPostSnapshotPayload.STREAM_CODEC.encode(buf, snapshot);
        TradingPostSnapshotPayload copy = TradingPostSnapshotPayload.STREAM_CODEC.decode(buf);
        check(helper, snapshot.rows(), copy.rows(), "rows");
        check(helper, snapshot.pos(), copy.pos(), "position");
        check(helper, "Village", copy.villageName(), "village name");
        check(helper, 4L, copy.credit(), "credit");
        check(helper, 12L, copy.emeraldsHeld(), "emeralds");
        check(helper, 5, copy.lotSize(), "lot size");
        check(helper, "ok", copy.message().getString(), "message");
        check(helper, true, copy.open(), "open");
        check(helper, 0, buf.readableBytes(), "nothing left over");

        var request = new TradeRequestPayload(new BlockPos(1, 2, 3), ResourceLocation.parse("minecraft:cod"), false, 12, 96);
        RegistryFriendlyByteBuf requestBuf = new RegistryFriendlyByteBuf(Unpooled.buffer(), helper.getLevel().registryAccess());
        TradeRequestPayload.STREAM_CODEC.encode(requestBuf, request);
        check(helper, request, TradeRequestPayload.STREAM_CODEC.decode(requestBuf), "trade request");
        helper.succeed();
    }
}
