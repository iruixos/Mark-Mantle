package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Point;
import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.block.banner.Pattern;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.type.Bed;
import org.bukkit.block.data.type.Lantern;
import org.bukkit.block.sign.Side;
import org.bukkit.block.sign.SignSide;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.entity.Villager;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.scheduler.BukkitScheduler;

import java.lang.reflect.Proxy;
import java.util.*;
import java.util.function.Supplier;

import static com.iruixos.markandmantle.FixtureServer.stub;
import static com.iruixos.markandmantle.FixtureServer.unexpected;

/** Paper snapshots and chunk storage for a single main-thread hall, with injectable interruption points. */
final class BoardWorld {
    static final UUID ID = UUID.fromString("f33c0c8f-6464-4268-94e6-6c3ef8247569");
    private final Map<Point, Block> blocksByPosition = new HashMap<>();
    final Map<Point, Cell> cells = new HashMap<>();
    final Set<Long> unloaded = new HashSet<>();
    final Map<Long, PersistentDataContainer> chunkTags = new HashMap<>();
    final Thread mainThread = Thread.currentThread();
    final java.util.concurrent.BlockingQueue<Runnable> fromWorker = new java.util.concurrent.LinkedBlockingQueue<>();
    Point interruptTile, interruptRemoval;
    int saves, writes, villagerTeleports;
    int coreProtectRequests;
    java.util.concurrent.CompletableFuture<Void> chunkLoad = java.util.concurrent.CompletableFuture.completedFuture(null);
    boolean flatTerrain;
    Biome biome;
    final List<org.bukkit.entity.Player> players = new ArrayList<>();
    final List<org.bukkit.entity.Entity> occupants = new ArrayList<>();
    final List<Villager> villagers = new ArrayList<>();
    final List<Runnable> delayed = new ArrayList<>();
    final List<Runnable> repeating = new ArrayList<>();
    final List<Long> scheduledDelays = new ArrayList<>();
    record Lid(Point point, Material material, boolean open) {}
    record PlayedSound(Location at, Sound sound, SoundCategory category, float volume, float pitch) {}
    final List<Lid> lids = new ArrayList<>();
    final List<PlayedSound> sounds = new ArrayList<>();
    final Map<String,org.bukkit.plugin.Plugin> plugins = new HashMap<>();
    Runnable afterSave = () -> {};
    Runnable mapInitialized = () -> {};
    final org.bukkit.command.ConsoleCommandSender console = stub(org.bukkit.command.ConsoleCommandSender.class,
            (m,a) -> m.equals("sendMessage") ? null : unexpected(m));
    final World world = stub(World.class, (m,a) -> switch (m) {
        case "getBlockAt" -> a[0] instanceof Location loc
                ? block(new Point(loc.getBlockX(), loc.getBlockY(), loc.getBlockZ()))
                : block(new Point((int)a[0], (int)a[1], (int)a[2]));
        case "getUID" -> ID;
        case "getDifficulty" -> Difficulty.NORMAL;
        case "getName" -> "willowmere";
        case "getMinHeight" -> -64;
        case "getMaxHeight" -> 320;
        case "getHighestBlockYAt" -> 127;
        case "getWorldBorder" -> stub(WorldBorder.class,(method,args) -> method.equals("isInside") ? true : unexpected(method));
        case "getChunkAtAsync" -> chunkLoad.thenApply(ignored -> chunk((int)a[0], (int)a[1]));
        case "strikeLightningEffect", "spawnParticle" -> null;
        case "playSound" -> {
            if (a.length == 5 && a[0] instanceof Location at && a[1] instanceof Sound sound && a[2] instanceof SoundCategory category)
                sounds.add(new PlayedSound(at,sound,category,(float)a[3],(float)a[4]));
            yield null;
        }
        case "spawn" -> a[1] == org.bukkit.entity.BlockDisplay.class
                ? stub(org.bukkit.entity.BlockDisplay.class, (method,args) -> switch (method) { case "remove" -> null; case "isValid" -> true; default -> unexpected(method); })
                : spawnVillager(a);
        case "getChunkAt" -> chunk((int)a[0], (int)a[1]);
        case "getPlayers" -> List.copyOf(players);
        case "getEntitiesByClass" -> a[0] == Villager.class ? List.copyOf(villagers) : List.of();
        case "getNearbyEntities" -> occupants.stream()
                .filter(entity -> entity.getBoundingBox().overlaps((org.bukkit.util.BoundingBox) a[0]))
                .filter(entity -> a.length == 1 || ((java.util.function.Predicate<org.bukkit.entity.Entity>) a[1]).test(entity)).toList();
        case "isChunkLoaded" -> !unloaded.contains(Chunk.getChunkKey((int)a[0], (int)a[1]));
        case "save" -> { saves++; afterSave.run(); yield null; }
        default -> unexpected(m);
    });

    java.util.function.BiFunction<String,Object[],Object> extraServer = (m,a) -> unexpected(m);

    @SuppressWarnings("unchecked")
    private Villager spawnVillager(Object[] args) {
        var values = new HashMap<String, Object>();
        var tags = tags();
        Location location = ((Location) args[0]).clone();
        values.put("BodyYaw", location.getYaw());
        var villager = stub(Villager.class, (method, params) -> switch (method) {
            case "getWorld" -> world;
            case "getLocation" -> location.clone();
            case "teleport" -> {
                var to = (Location) params[0];
                location.set(to.getX(), to.getY(), to.getZ());
                location.setYaw(to.getYaw());
                location.setPitch(to.getPitch());
                values.put("BodyYaw", to.getYaw());
                villagerTeleports++;
                yield true;
            }
            case "getPersistentDataContainer" -> tags;
            case "getVillagerType", "getProfession", "getBodyYaw" -> values.get(method.substring(3));
            case "setVillagerType", "setProfession", "setBodyYaw" -> values.put(method.substring(3), params[0]);
            case "getYaw" -> location.getYaw();
            case "setRotation" -> { location.setYaw((float) params[0]); location.setPitch((float) params[1]); yield null; }
            case "customName", "setCustomNameVisible", "setAI", "setInvulnerable", "setCollidable", "setPersistent" -> null;
            case "isValid" -> true;
            case "remove" -> villagers.removeIf(npc -> npc.getPersistentDataContainer() == tags);
            default -> unexpected(method);
        });
        if (args.length > 2) ((java.util.function.Consumer<Villager>) args[2]).accept(villager);
        villagers.add(villager);
        return villager;
    }

    BoardWorld() throws Exception {
        var scheduler = stub(BukkitScheduler.class, (m,a) -> {
            if (m.equals("runTaskLater")) {
                delayed.add((Runnable)a[1]);
                scheduledDelays.add((long)a[2]);
                return null;
            }
            if (m.equals("getPendingTasks") || m.equals("getActiveWorkers")) return List.of();
            if (m.equals("runTaskTimer")) {
                repeating.add((Runnable)a[1]);
                return null;
            }
            if (!m.equals("runTask")) return unexpected(m);
            if (Thread.currentThread() == mainThread) ((Runnable)a[1]).run();
            else fromWorker.add((Runnable)a[1]);
            return null;
        });
        var server = stub(Server.class, (m,a) -> switch (m) {
            case "isPrimaryThread" -> Thread.currentThread() == mainThread;
            case "getMinecraftVersion" -> "26.4.1";
            case "getBukkitVersion", "getVersion" -> "26.4.1-fixture";
            case "getWorlds" -> List.of(world);
            case "getPlayer" -> players.stream().filter(p -> p.getUniqueId().equals(a[0])).findFirst().orElse(null);
            case "getOnlinePlayers" -> List.copyOf(players);
            case "getOfflinePlayerIfCached" -> null;
            case "createMap" -> {
                mapInitialized.run();
                yield stub(org.bukkit.map.MapView.class,(method,args)->switch(method){
                    case "getId" -> 22;
                    case "setScale","setCenterX","setCenterZ","setTrackingPosition","setUnlimitedTracking" -> null;
                    default -> unexpected(method);
                });
            }
            case "getPlayerExact" -> players.stream().filter(p -> p.getName().equals(a[0])).findFirst().orElse(null);
            case "getTag" -> {
                boolean banners = NamespacedKey.minecraft("banners").equals(a[1]);
                yield stub(Tag.class, (method, args) -> method.equals("isTagged")
                        ? banners && ((Material) args[0]).name().endsWith("_BANNER") : unexpected(method));
            }
            case "getConsoleSender" -> console;
            case "getSpawnRadius" -> 0;
            case "getWorld" -> world;
            case "getScheduler" -> scheduler;
            case "getPluginManager" -> stub(org.bukkit.plugin.PluginManager.class, (method,args) -> switch (method) {
                case "getPlugin" -> {
                    if ("CoreProtect".equals(args[0])) coreProtectRequests++;
                    yield plugins.get(args[0]);
                }
                case "registerEvents" -> null;
                default -> unexpected(method);
            });
            case "createBlockData" -> a[0] instanceof Material mat ? data(mat) : parse((String)a[0]);
            default -> extraServer.apply(m,a);
        });
        var singleton = Bukkit.class.getDeclaredField("server");
        singleton.setAccessible(true);
        singleton.set(null,server);
        var blocks = Material.class.getDeclaredField("blockType");
        blocks.setAccessible(true);
        for (Material mat : Material.values()) {
            var type = stub(BlockType.class,(m,a) -> switch (m) {
                case "isAir" -> mat == Material.AIR;
                case "isSolid", "isOccluding" -> mat == Material.DIRT;
                default -> false;
            });
            blocks.set(mat, (Supplier<?>) () -> type);
        }
        var items = Material.class.getDeclaredField("itemType");
        items.setAccessible(true);
        var book = stub(ItemType.class,(m,a) -> m.equals("createItemStack") ? new Book() : unexpected(m));
        var currency = stub(ItemType.class,(m,a) -> m.equals("getMaxStackSize") ? 64 : unexpected(m));
        for (Material material : List.of(Material.EMERALD, Material.DIAMOND, Material.GOLD_NUGGET, Material.NETHERITE_SCRAP, Material.COPPER_INGOT))
            items.set(material,(Supplier<?>) () -> currency);
        items.set(Material.WRITTEN_BOOK,(Supplier<?>) () -> book);
    }

    static PersistentDataContainer tags() {
        Map<Object,Object> values = new HashMap<>();
        return stub(PersistentDataContainer.class,(m,a) -> switch (m) {
            case "set" -> values.put(a[0],a[2]);
            case "remove" -> values.remove(a[0]);
            case "isEmpty" -> values.isEmpty();
            case "getKeys" -> Set.copyOf(values.keySet());
            case "get" -> values.get(a[0]);
            case "getOrDefault" -> values.getOrDefault(a[0], a[2]);
            case "has" -> values.containsKey(a[0]);
            default -> unexpected(m);
        });
    }

    static final class Book extends ItemStack {
        String title, author;
        List<Component> pages = List.of();
        final BookMeta meta = stub(BookMeta.class,(m,a) -> switch (m) {
            case "setTitle" -> { title=(String)a[0]; yield true; }
            case "setAuthor" -> { author=(String)a[0]; yield null; }
            case "addPages" -> { pages=List.of((Component[])a[0]); yield null; }
            case "getAuthor" -> author;
            case "getTitle" -> title;
            case "pages" -> pages;
            default -> unexpected(m);
        });
        public boolean equals(Object other) {
            if (!(other instanceof ItemStack stack) || !(stack.getItemMeta() instanceof BookMeta b)) return false;
            return Objects.equals(title,b.getTitle()) && Objects.equals(author,b.getAuthor()) && pages.equals(b.pages());
        }
        public int hashCode() { return Objects.hash(title,author,pages); }
        public boolean isEmpty() { return false; }
        public ItemMeta getItemMeta() { return meta; }
        public boolean setItemMeta(ItemMeta newMeta) { return meta == newMeta; }
    }

    private BlockData parse(String serialized) {
        String[] parts = serialized.substring("minecraft:".length()).split("\\[",2);
        var props = new TreeMap<String,String>();
        if (parts.length == 2) for (String property : parts[1].replace("]","").split(",")) {
            var pair = property.split("=");
            props.put(pair[0],pair[1]);
        }
        return data(Material.valueOf(parts[0].toUpperCase(Locale.ROOT)),props);
    }

    BlockData data(Material mat) { return data(mat,new TreeMap<>()); }

    private BlockData data(Material mat, TreeMap<String,String> props) {
        Class<?> api = mat == Material.LECTERN ? org.bukkit.block.data.type.Lectern.class
                : mat == Material.DARK_OAK_SIGN || mat.name().endsWith("_BANNER") && !mat.name().endsWith("_WALL_BANNER")
                    ? org.bukkit.block.data.Rotatable.class
                : mat == Material.SEA_PICKLE ? org.bukkit.block.data.type.SeaPickle.class
                : mat.name().endsWith("COPPER_CHEST") ? org.bukkit.block.data.type.Chest.class
                : mat == Material.POLISHED_BLACKSTONE_BUTTON ? org.bukkit.block.data.type.Switch.class
                : mat.name().endsWith("_SLAB") ? org.bukkit.block.data.type.Slab.class
                : mat.name().endsWith("_FENCE") ? org.bukkit.block.data.MultipleFacing.class
                : mat.name().endsWith("_TRAPDOOR") ? org.bukkit.block.data.type.TrapDoor.class
                : mat == Material.CANDLE || mat == Material.CAMPFIRE ? org.bukkit.block.data.Lightable.class
                : mat.name().endsWith("_DOOR") ? org.bukkit.block.data.type.Door.class
                : mat.name().endsWith("_BED") ? Bed.class : mat == Material.LANTERN ? Lantern.class : Directional.class;
        return (BlockData)Proxy.newProxyInstance(api.getClassLoader(),new Class<?>[]{api},(self,m,a) -> {
            String id = "minecraft:" + mat.name().toLowerCase(Locale.ROOT) + (props.isEmpty() ? "" : "[" +
                    String.join(",",props.entrySet().stream().map(Object::toString).toList()) + "]");
            return switch (m.getName()) {
                case "getMaterial" -> mat;
                case "getLightEmission" -> mat == Material.LANTERN ? 15 : mat == Material.WALL_TORCH ? 14 : 0;
                case "isWaterlogged" -> Boolean.parseBoolean(props.getOrDefault("waterlogged", mat == Material.SEA_PICKLE ? "true" : "false"));
                case "setWaterlogged" -> props.put("waterlogged", a[0].toString());
                case "isOccupied" -> false;
                case "isSupported" -> true;
                case "isFaceSturdy" -> mat==Material.DIRT || mat.name().endsWith("_PLANKS") || mat.name().endsWith("_LOG")
                        || mat.name().endsWith("_WOOD") || mat.name().endsWith("_BRICKS") || mat.name().endsWith("TERRACOTTA")
                        || mat.name().endsWith("SANDSTONE") || mat.name().endsWith("_GLASS") || mat==Material.PACKED_MUD
                        || mat==Material.CALCITE || mat==Material.POLISHED_ANDESITE;
                case "clone" -> data(mat,new TreeMap<>(props));
                case "setRotation" -> {
                    int index = List.of(BlockFace.SOUTH, BlockFace.WEST, BlockFace.NORTH, BlockFace.EAST).indexOf(a[0]);
                    if (index < 0) throw new AssertionError(a[0]);
                    props.put("rotation", String.valueOf(index * 4));
                    yield null;
                }
                case "rotate" -> {
                    var cardinal = List.of("north","east","south","west");
                    int turn = switch ((org.bukkit.block.structure.StructureRotation)a[0]) {
                        case NONE -> 0;
                        case CLOCKWISE_90 -> 1;
                        case CLOCKWISE_180 -> 2;
                        case COUNTERCLOCKWISE_90 -> 3;
                    };
                    var old = new TreeMap<>(props);
                    for (String key : cardinal) props.remove(key);
                    for (String key : cardinal) if (old.containsKey(key))
                        props.put(cardinal.get((cardinal.indexOf(key)+turn)%4),old.get(key));
                    int direction = cardinal.indexOf(props.getOrDefault("facing",""));
                    if (direction>=0) props.put("facing",cardinal.get((direction+turn)%4));
                    if (props.containsKey("rotation"))
                        props.put("rotation",String.valueOf((Integer.parseInt(props.get("rotation"))+turn*4)%16));
                    if (turn%2==1 && Set.of("x","z").contains(props.getOrDefault("axis","")))
                        props.put("axis","x".equals(props.get("axis")) ? "z" : "x");
                    yield null;
                }
                case "setFace" -> props.put(a[0].toString(),a[1].toString());
                case "getType" -> self instanceof org.bukkit.block.data.type.Slab
                        ? org.bukkit.block.data.type.Slab.Type.valueOf(props.getOrDefault("type","bottom").toUpperCase(Locale.ROOT))
                        : org.bukkit.block.data.type.Chest.Type.SINGLE;
                case "setType" -> props.put("type",a[0].toString().toLowerCase(Locale.ROOT));
                case "getAttachedFace" -> org.bukkit.block.data.FaceAttachable.AttachedFace.valueOf(props.get("attachedface").toUpperCase(Locale.ROOT));
                case "getFacing" -> BlockFace.valueOf(props.getOrDefault("facing", "north").toUpperCase(Locale.ROOT));
                case "setAttachedFace","setHalf","setHinge","setPart","setHanging","setFacing","setLit" -> props.put(m.getName().substring(3).toLowerCase(Locale.ROOT),
                        a[0].toString().toLowerCase(Locale.ROOT));
                case "setPowered","setHasBook" -> {
                    String key = m.getName().equals("setPowered") ? "powered" : "has_book";
                    if ((boolean)a[0]) props.put(key,"true"); else props.remove(key);
                    yield null;
                }
                case "getAsString","toString" -> id;
                case "hashCode" -> id.hashCode();
                case "equals" -> a[0] instanceof BlockData b && id.equals(b.getAsString());
                case "createBlockState" -> new Cell((BlockData)self).snapshot(null);
                default -> unexpected(m.getName());
            };
        });
    }

    final class Cell {
        BlockData shape;
        ItemStack book;
        ItemStack cooking;
        List<Pattern> patterns = List.of();
        boolean waxed, glowing, stored, lidOpen;
        DyeColor color = DyeColor.BLACK;
        final PersistentDataContainer tags = tags();
        final Map<Side,List<Component>> text = new EnumMap<>(Side.class);
        Cell(BlockData shape) {
            this.shape=shape;
            for (Side side : Side.values()) text.put(side,new ArrayList<>(Collections.nCopies(4,Component.empty())));
        }
        BlockState snapshot(Point point) {
            Material mat = shape.getMaterial();
            Class<? extends BlockState> type = mat.name().endsWith("COPPER_CHEST") ? Chest.class : mat == Material.LECTERN ? Lectern.class : mat.name().endsWith("_SIGN")
                    ? Sign.class : mat.name().endsWith("_BANNER") ? Banner.class
                    : mat == Material.BARREL ? org.bukkit.block.Barrel.class
                    : mat == Material.CAMPFIRE ? org.bukkit.block.Campfire.class : BlockState.class;
            Class<? extends Inventory> inventoryType = mat == Material.LECTERN ? LecternInventory.class : Inventory.class;
            return stub(type,(m,a) -> switch (m) {
                case "getBlock" -> block(point);
                case "getBlockData" -> shape.clone();
                case "setBlockData" -> { shape=(BlockData)a[0]; yield null; }
                case "getType" -> mat;
                case "open", "close" -> {
                    boolean open = m.equals("open");
                    checkLidChange(open,point,mat);
                    yield null;
                }
                case "isOpen" -> lidOpen;
                case "getPersistentDataContainer" -> tags;
                case "getSize" -> 4;
                case "getItem" -> (int)a[0] == 0 ? cooking : null;
                case "isCookingDisabled" -> false;
                case "getCookTime", "getCookTimeTotal" -> 0;
                case "getInventory","getBlockInventory" -> stub(inventoryType, (call,args) -> switch (call) {
                    case "getLocation" -> block(point).getLocation();
                    case "isEmpty" -> !stored;
                    case "getContents" -> new ItemStack[0];
                    case "getViewers" -> List.of();
                    case "clear" -> null;
                    default -> unexpected(call);
                });
                case "getSnapshotInventory" -> stub(LecternInventory.class,(call,args) -> switch (call) {
                    case "isEmpty" -> !stored && book == null;
                    case "clear" -> { book=null; yield null; }
                    case "getItem" -> book;
                    case "setItem" -> { book=(ItemStack)args[1]; yield null; }
                    default -> unexpected(call);
                });
                case "getSide" -> {
                    List<Component> lines=text.get((Side)a[0]);
                    yield stub(SignSide.class,(call,args) -> switch (call) {
                        case "line" -> args.length == 1 ? lines.get((int)args[0]) : lines.set((int)args[0],(Component)args[1]);
                        case "lines" -> lines;
                        case "getColor" -> color;
                        case "setColor" -> { color = (DyeColor)args[0]; yield null; }
                        case "isGlowingText" -> glowing;
                        case "setGlowingText" -> { glowing = (boolean)args[0]; yield null; }
                        default -> unexpected(call);
                    });
                }
                case "isLocked", "hasLootTable" -> false;
                case "getSeed" -> 0L;
                case "getAllowedEditorUniqueId","customName" -> null;
                case "isOperatorFeaturesAllowed" -> false;
                case "getPatterns" -> List.copyOf(patterns);
                case "setPatterns" -> { patterns = List.copyOf((List<Pattern>) a[0]); yield null; }
                case "getBaseColor" -> DyeColor.valueOf(mat.name().replace("_WALL_BANNER", "").replace("_BANNER", ""));
                case "copy" -> {
                    var at = (Location) a[0];
                    var copy = new Cell(shape.clone());
                    copy.patterns = patterns;
                    yield copy.snapshot(new Point(at.getBlockX(), at.getBlockY(), at.getBlockZ()));
                }
                case "isWaxed" -> waxed;
                case "setWaxed" -> { waxed=(boolean)a[0]; yield null; }
                case "update" -> {
                    if (point != null && mat.name().endsWith("_BANNER") && cell(point) != this) {
                        block(point).setBlockData(shape, false);
                        cell(point).patterns = patterns;
                    }
                    yield true;
                }
                default -> unexpected(m);
            });
        }
        private void checkLidChange(boolean open, Point point, Material material) {
            if (open == lidOpen) throw new AssertionError("duplicate lid transition at "+point);
            lidOpen=open;
            lids.add(new Lid(point,material,open));
        }
    }

    Cell cell(Point p) { return cells.computeIfAbsent(p, point ->
            new Cell(data(flatTerrain && point.y() <= 127 ? Material.DIRT : Material.AIR))); }

    Chunk chunk(int x, int z) {
        return stub(Chunk.class,(m,a) -> switch (m) {
            case "getPersistentDataContainer" -> chunkTags.computeIfAbsent(Chunk.getChunkKey(x,z), ignored -> tags());
            case "getWorld" -> world;
            case "getEntities" -> new org.bukkit.entity.Entity[0];
            case "getTileEntities" -> {
                FixtureServer.check(!unloaded.contains(Chunk.getChunkKey(x,z)), "diagnostic read an unloaded chunk");
                @SuppressWarnings("unchecked")
                var filter = (java.util.function.Predicate<Block>)a[0];
                yield cells.keySet().stream().filter(p -> (p.x() >> 4) == x && (p.z() >> 4) == z)
                        .map(this::block).filter(filter).map(Block::getState).filter(TileState.class::isInstance).toList();
            }
            case "isEntitiesLoaded" -> true;
            case "getX" -> x;
            case "getZ" -> z;
            default -> unexpected(m);
        });
    }

    Block block(Point p) {
        return blocksByPosition.computeIfAbsent(p, ignored -> stub(Block.class,(m,a) -> switch (m) {
            case "getType" -> cell(p).shape.getMaterial();
            // The board fixture models a settled source. Paper tests cover actual propagation.
            case "getLightFromBlocks" -> (byte) cell(p).shape.getLightEmission();
            case "getBiome" -> biome;
            case "isPassable" -> cell(p).shape.getMaterial().isAir();
            case "isLiquid" -> false;
            case "getBlockData" -> cell(p).shape.clone();
            case "getRelative" -> {
                var face = (BlockFace)a[0];
                yield block(new Point(p.x() + face.getModX(), p.y() + face.getModY(), p.z() + face.getModZ()));
            }
            case "getChunk" -> chunk(p.x() >> 4,p.z() >> 4);
            case "getWorld" -> world;
            case "getX" -> p.x();
            case "getY" -> p.y();
            case "getZ" -> p.z();
            case "getState" -> cell(p).snapshot(p);
            case "getLocation" -> new Location(world, p.x(), p.y(), p.z());
            case "setType" -> {
                if (p.equals(interruptRemoval)) { interruptRemoval=null; throw new IllegalStateException("injected cleanup interruption"); }
                writes++; cells.put(p, new Cell(data((Material)a[0]))); yield null;
            }
            case "setBlockData" -> {
                writes++;
                cells.put(p,new Cell(((BlockData)a[0]).clone()));
                if (p.equals(interruptTile)) {
                    interruptTile=null;
                    throw new IllegalStateException("fixture interrupted after block placement at " + p);
                }
                yield null;
            }
            default -> unexpected(m);
        }));
    }
}
