package com.iruixos.markandmantle;

import static org.bukkit.Material.*;

import com.iruixos.markandmantle.GuildData.Hall;
import com.iruixos.markandmantle.GuildData.Point;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.bukkit.DyeColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.block.Banner;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.banner.Pattern;
import org.bukkit.block.banner.PatternType;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Villager;

/** Stock wall mounts and furnishings in hall-local coordinates. */
enum HallStyle {
  STONEWATCH(
      GREEN_WALL_BANNER,
      new Mount(5, 4, 0, STRIPPED_DARK_OAK_LOG),
      new Mount(0, 7, 16, STRIPPED_DARK_OAK_LOG),
      on(4, 1, 6, BOOKSHELF, SPRUCE_PLANKS),
      on(7, 2, 3, POTTED_SPRUCE_SAPLING, BARREL)),
  RED_MESA(
      ORANGE_WALL_BANNER,
      new Mount(6, 3, 0, STRIPPED_ACACIA_LOG),
      new Mount(4, 4, 13, TERRACOTTA),
      on(-4, 2, 13, DECORATED_POT, BOOKSHELF),
      on(4, 2, 13, POTTED_CACTUS, CHISELED_BOOKSHELF)),
  FROSTLINE(
      LIGHT_BLUE_WALL_BANNER,
      new Mount(2, 3, 1, CHISELED_STONE_BRICKS),
      new Mount(1, 3, 8, STONE_BRICKS),
      on(4, 2, 6, AMETHYST_CLUSTER, BOOKSHELF),
      on(4, 2, 7, POTTED_SPRUCE_SAPLING, BARREL),
      hanging(-6, -7, 10, STONE_BRICKS),
      hanging(-4, 5, 9, POLISHED_ANDESITE),
      hanging(3, 11, 10, POLISHED_ANDESITE),
      hanging(-5, 11, 4, POLISHED_ANDESITE),
      hanging(-3, 11, 4, POLISHED_ANDESITE),
      hanging(4, 17, 10, POLISHED_ANDESITE),
      hanging(5, 17, 5, POLISHED_ANDESITE),
      new HallFixture(new Point(-6, 2, 2), WALL_TORCH, BlockFace.NORTH, CRACKED_STONE_BRICKS),
      new HallFixture(new Point(-8, 2, 8), WALL_TORCH, BlockFace.EAST, STONE_BRICKS),
      new HallFixture(new Point(-6, 2, 15), WALL_TORCH, BlockFace.SOUTH, CRACKED_STONE_BRICKS),
      hanging(-2, -7, 11, STONE_BRICKS),
      new HallFixture(new Point(6, 2, 2), WALL_TORCH, BlockFace.NORTH, STONE_BRICKS),
      new HallFixture(new Point(8, 2, 8), WALL_TORCH, BlockFace.WEST, STONE_BRICKS),
      new HallFixture(new Point(6, 2, 15), WALL_TORCH, BlockFace.SOUTH, STONE_BRICKS),
      hanging(2, -7, 11, STONE_BRICKS)),
  TIDEGLASS(
      CYAN_WALL_BANNER,
      new Mount(3, 4, 0, STRIPPED_SPRUCE_LOG),
      new Mount(3, 10, 10, STRIPPED_SPRUCE_LOG),
      on(9, 1, 16, CYAN_WOOL, SPRUCE_PLANKS),
      on(9, 1, 17, WHITE_WOOL, SPRUCE_PLANKS)),
  SUNSPIRE(
      ORANGE_WALL_BANNER,
      new Mount(3, 4, 0, RED_TERRACOTTA),
      new Mount(9, 4, 18, STRIPPED_ACACIA_WOOD),
      on(-10, 2, 6, POTTED_ACACIA_SAPLING, BOOKSHELF),
      on(-9, 2, 18, PUMPKIN, HAY_BLOCK),
      hanging(0, 3, 1, STRIPPED_ACACIA_WOOD),
      new HallFixture(new Point(0, 3, 22), WALL_TORCH, BlockFace.SOUTH, STRIPPED_ACACIA_WOOD),
      hanging(-13, 4, 6, HAY_BLOCK),
      hanging(-13, 4, 11, HAY_BLOCK),
      hanging(-13, 4, 18, HAY_BLOCK),
      on(-12, 1, 4, LANTERN, TERRACOTTA),
      hanging(-12, 4, 20, HAY_BLOCK),
      new HallFixture(new Point(-7, 2, 21), WALL_TORCH, BlockFace.EAST, STRIPPED_ACACIA_WOOD),
      on(-7, 1, 3, LANTERN, CUT_SANDSTONE),
      on(-1, 1, 11, LANTERN, YELLOW_TERRACOTTA),
      hanging(-4, 3, 9, ACACIA_PLANKS),
      hanging(-4, 3, 12, ACACIA_PLANKS),
      hanging(-4, 3, 17, ACACIA_PLANKS),
      hanging(-10, 4, 12, HAY_BLOCK),
      hanging(-10, 4, 17, HAY_BLOCK),
      hanging(-4, 5, 22, ACACIA_PLANKS),
      hanging(13, 4, 6, HAY_BLOCK),
      hanging(13, 4, 11, HAY_BLOCK),
      hanging(13, 4, 18, HAY_BLOCK),
      on(12, 1, 4, LANTERN, TERRACOTTA),
      hanging(12, 4, 20, HAY_BLOCK),
      new HallFixture(new Point(7, 2, 21), WALL_TORCH, BlockFace.WEST, STRIPPED_ACACIA_WOOD),
      on(7, 1, 3, LANTERN, CUT_SANDSTONE),
      on(1, 1, 11, LANTERN, YELLOW_TERRACOTTA),
      hanging(4, 3, 9, ACACIA_PLANKS),
      hanging(4, 3, 12, ACACIA_PLANKS),
      hanging(4, 3, 17, ACACIA_PLANKS),
      hanging(10, 4, 12, HAY_BLOCK),
      hanging(10, 4, 17, HAY_BLOCK),
      hanging(4, 5, 22, ACACIA_PLANKS)),
  WILLOWMERE(
      GREEN_WALL_BANNER,
      new Mount(6, 3, 0, STRIPPED_MANGROVE_LOG),
      new Mount(4, 8, 22, STRIPPED_MANGROVE_LOG),
      on(-8, 2, 22, POTTED_BROWN_MUSHROOM, BARREL),
      new HallFixture(new Point(-6, 4, 20), SPORE_BLOSSOM, BlockFace.UP, MANGROVE_PLANKS),
      on(-2, 2, 9, LANTERN, MUD_BRICKS),
      hanging(-6, 3, 16, STRIPPED_MANGROVE_WOOD),
      hanging(-7, 4, 0, WAXED_WEATHERED_CUT_COPPER),
      hanging(-9, 4, 22, MANGROVE_PLANKS),
      on(-7, 7, 16, LANTERN, STRIPPED_MANGROVE_WOOD),
      new HallFixture(new Point(-9, 8, 21), WALL_TORCH, BlockFace.WEST, STRIPPED_MANGROVE_LOG),
      new HallFixture(new Point(-11, 3, 17), WALL_TORCH, BlockFace.EAST, STRIPPED_MANGROVE_LOG),
      new HallFixture(new Point(-10, 1, 4), WALL_TORCH, BlockFace.NORTH, STRIPPED_MANGROVE_LOG),
      new HallFixture(new Point(-11, 2, 11), WALL_TORCH, BlockFace.EAST, STRIPPED_MANGROVE_LOG),
      new HallFixture(new Point(-11, 2, 23), WALL_TORCH, BlockFace.EAST, STRIPPED_MANGROVE_LOG),
      new HallFixture(new Point(-4, 9, 22), WALL_TORCH, BlockFace.NORTH, STRIPPED_MANGROVE_LOG),
      on(2, 2, 9, LANTERN, MUD_BRICKS),
      hanging(6, 3, 16, STRIPPED_MANGROVE_WOOD),
      hanging(7, 4, 0, WAXED_WEATHERED_CUT_COPPER),
      hanging(9, 4, 22, MANGROVE_PLANKS),
      on(7, 7, 16, LANTERN, STRIPPED_MANGROVE_WOOD),
      new HallFixture(new Point(9, 8, 21), WALL_TORCH, BlockFace.EAST, STRIPPED_MANGROVE_LOG),
      new HallFixture(new Point(11, 3, 17), WALL_TORCH, BlockFace.WEST, STRIPPED_MANGROVE_LOG),
      new HallFixture(new Point(10, 1, 4), WALL_TORCH, BlockFace.NORTH, STRIPPED_MANGROVE_LOG),
      new HallFixture(new Point(11, 2, 11), WALL_TORCH, BlockFace.WEST, STRIPPED_MANGROVE_LOG),
      new HallFixture(new Point(11, 2, 23), WALL_TORCH, BlockFace.WEST, STRIPPED_MANGROVE_LOG),
      new HallFixture(new Point(4, 9, 22), WALL_TORCH, BlockFace.NORTH, STRIPPED_MANGROVE_LOG),
      new HallFixture(new Point(0, 3, 24), WALL_TORCH, BlockFace.SOUTH, MUD_BRICKS));

  final Material banner;
  final List<HallFixture> fixtures;

  private record Mount(int across, int up, int in, Material backing) {
    void addTo(List<HallFixture> fixtures, Material banner) {
      if (across != 0) addAt(fixtures, banner, -across);
      addAt(fixtures, banner, across);
    }

    private void addAt(List<HallFixture> fixtures, Material banner, int u) {
      fixtures.add(new HallFixture(new Point(u, up, in), banner, BlockFace.NORTH, backing));
    }
  }

  HallStyle(Material banner, Mount outside, Mount inside, HallFixture... accents) {
    this.banner = banner;
    var fixtures = new ArrayList<HallFixture>();
    outside.addTo(fixtures, banner);
    inside.addTo(fixtures, banner);
    fixtures.addAll(List.of(accents));
    this.fixtures = List.copyOf(fixtures);
  }

  private static HallFixture hanging(int u, int y, int v, Material support) {
    return new HallFixture(new Point(u, y, v), LANTERN, BlockFace.UP, support);
  }

  private static HallFixture on(int u, int y, int v, Material material, Material support) {
    return new HallFixture(new Point(u, y, v), material, BlockFace.DOWN, support);
  }

  Villager.Type receptionistType() {
    return switch (this) {
      case STONEWATCH -> Villager.Type.TAIGA;
      case RED_MESA -> Villager.Type.DESERT;
      case FROSTLINE -> Villager.Type.SNOW;
      case TIDEGLASS -> Villager.Type.JUNGLE;
      case SUNSPIRE -> Villager.Type.SAVANNA;
      case WILLOWMERE -> Villager.Type.SWAMP;
    };
  }

  List<Pattern> patterns() {
    return switch (this) {
      case STONEWATCH ->
          List.of(
              new Pattern(DyeColor.LIGHT_GRAY, PatternType.BRICKS),
              new Pattern(DyeColor.GREEN, PatternType.TRIANGLE_BOTTOM),
              new Pattern(DyeColor.YELLOW, PatternType.BORDER));
      case RED_MESA ->
          List.of(
              new Pattern(DyeColor.YELLOW, PatternType.STRIPE_MIDDLE),
              new Pattern(DyeColor.RED, PatternType.TRIANGLES_BOTTOM),
              new Pattern(DyeColor.BROWN, PatternType.STRIPE_BOTTOM));
      case FROSTLINE ->
          List.of(
              new Pattern(DyeColor.CYAN, PatternType.TRIANGLES_BOTTOM),
              new Pattern(DyeColor.WHITE, PatternType.RHOMBUS),
              new Pattern(DyeColor.LIGHT_GRAY, PatternType.BORDER));
      case TIDEGLASS ->
          List.of(
              new Pattern(DyeColor.WHITE, PatternType.TRIANGLE_BOTTOM),
              new Pattern(DyeColor.BLUE, PatternType.STRIPE_BOTTOM),
              new Pattern(DyeColor.LIGHT_BLUE, PatternType.BORDER));
      case SUNSPIRE ->
          List.of(
              new Pattern(DyeColor.RED, PatternType.GRADIENT_UP),
              new Pattern(DyeColor.YELLOW, PatternType.CIRCLE),
              new Pattern(DyeColor.WHITE, PatternType.TRIANGLES_TOP));
      case WILLOWMERE ->
          List.of(
              new Pattern(DyeColor.CYAN, PatternType.GRADIENT_UP),
              new Pattern(DyeColor.LIME, PatternType.FLOWER),
              new Pattern(DyeColor.BROWN, PatternType.STRIPE_BOTTOM));
    };
  }

  // These decorative standards already existed in earlier templates. Rank boards have their own
  // colours.
  List<HallFixture> stockStandards() {
    return switch (this) {
      case STONEWATCH ->
          StonewatchInterior.FIXTURES.stream().filter(f -> f.material() == GREEN_BANNER).toList();
      case RED_MESA ->
          Stream.concat(RedMesaLodge.MEETING_FIXTURES.stream(), RedMesaLodge.BUNK_FIXTURES.stream())
              .filter(f -> Tag.BANNERS.isTagged(f.material()))
              .toList();
      case SUNSPIRE -> SunspireHall.RECEPTION_BANNERS;
      default -> List.of();
    };
  }

  List<Point> standards(Hall hall) {
    var original =
        Stream.concat(
                fixtures.stream().filter(f -> f.material() == banner), stockStandards().stream())
            .map(f -> hall.at(f.position()));
    if (hall.needsExpansion()) return original.toList();
    return Stream.concat(original, HallExpansion.of(hall.layout()).flags(hall).stream()).toList();
  }

  Banner crest(BlockData shape) {
    Banner state = (Banner) shape.createBlockState();
    state.setPatterns(patterns());
    return state;
  }

  void placeCrest(Block block, BlockData shape) {
    boolean existing = shape.equals(block.getBlockData());
    // Retain the stock tile's components when adding layers to an existing standard.
    var source = existing ? block.getState() : shape.createBlockState();
    var state = (Banner) source.copy(block.getLocation());
    var layers = patterns();
    state.setPatterns(layers);
    if (!state.update(!existing, false)
        || !(block.getState() instanceof Banner placed)
        || !placed.getBlockData().equals(shape)
        || !placed.getPatterns().equals(layers)) {
      throw new IllegalStateException("Could not place guild banner at " + block.getLocation());
    }
  }

  static NamespacedKey marker(Hall hall, Point local) {
    return MarkAndMantle.guildKey(
        "hall_decor/" + hall.id() + "/" + local.x() + "_" + local.y() + "_" + local.z());
  }
}
