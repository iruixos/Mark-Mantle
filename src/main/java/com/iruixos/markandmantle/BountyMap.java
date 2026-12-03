package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Hall;
import com.iruixos.markandmantle.GuildData.Hunt;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.MapCanvas;
import org.bukkit.map.MapCursor;
import org.bukkit.map.MapRenderer;
import org.bukkit.map.MapView;

import java.awt.Color;
import java.util.Collections;
import java.util.Set;
import java.util.Map;
import java.util.HashMap;
import java.util.UUID;
import java.util.WeakHashMap;

final class BountyMap extends MapRenderer {
    private static final Color SEARCH_RING = Color.RED;
    private final UUID huntId;
    private final int radius;
    private final Set<MapCanvas> painted = Collections.newSetFromMap(new WeakHashMap<>());

    private BountyMap(Hunt hunt) {
        huntId = hunt.id();
        radius = hunt.radius() / 4;
    }

    /** The index stores guild identifiers and coordinates. Paper owns each MapView and canvas. */
    static final class Index {
        private final GuildData guild;
        private final Map<Integer,UUID> owners = new HashMap<>();
        private final Map<Integer,GuildData.Point> completed = new HashMap<>();

        Index(GuildData guild) {
            this.guild = guild;
            guild.hunts.forEach(this::issued);
        }

        void issued(UUID owner, Hunt hunt) {
            owners.put(hunt.mapId(), owner);
        }

        void completed(int id, GuildData.Point site) {
            owners.remove(id);
            completed.put(id, site);
        }

        void historical(int id, GuildData.Point site) {
            if (!guild.retiredMap(id)) completed.putIfAbsent(id, site);
        }

        void initialize(MapView view) {
            int id = view.getId();
            if (guild.retiredMap(id)) {
                owners.remove(id);
                completed.remove(id);
                retire(view);
                return;
            }
            UUID owner = owners.get(id);
            if (owner != null) {
                Hunt hunt = guild.hunts.get(owner);
                if (hunt != null && hunt.mapId() == id) {
                    mark(view, hunt);
                    return;
                }
                // A party member can hold the last unclaimed copy after the leader claims.
                owners.remove(id);
                for (var member : guild.hunts.entrySet()) {
                    if (member.getValue().mapId() == id) {
                        issued(member.getKey(), member.getValue());
                        mark(view,member.getValue());
                        return;
                    }
                }
            }
            var site = completed.get(id);
            if (site != null) terminal(view, new Terminal(site.x(), site.z(), false));
        }
    }

    static MapView create(World world, int x, int z) {
        MapView map = Bukkit.createMap(world);
        map.setScale(MapView.Scale.NORMAL);
        map.setCenterX(x);
        map.setCenterZ(z);
        map.setTrackingPosition(true);
        map.setUnlimitedTracking(true);
        return map;
    }

    static MapView restore(Hunt hunt) {
        MapView view = Bukkit.getMap(hunt.mapId());
        if (view != null) {
            mark(view, hunt);
        }
        return view;
    }

    static void mark(MapView view, Hunt hunt) {
        if (hunt.complete()) {
            terminal(view, new Terminal(hunt.site()==null ? hunt.x() : hunt.site().x(),
                    hunt.site()==null ? hunt.z() : hunt.site().z(), false));
            return;
        }
        boolean installed = false;
        for (MapRenderer renderer : view.getRenderers()) {
            if (renderer instanceof Terminal existing) {
                terminal(view, existing);
                return;
            }
            if (renderer instanceof BountyMap old) {
                if (!installed && old.huntId.equals(hunt.id())) installed = true;
                else view.removeRenderer(renderer);
            }
        }
        if (!installed) view.addRenderer(new BountyMap(hunt));
    }

    static void complete(int id,int x,int z) {
        MapView view=Bukkit.getMap(id);
        if (view != null) terminal(view, new Terminal(x,z,false));
    }

    static void retire(int mapId) {
        MapView view = Bukkit.getMap(mapId);
        if (view != null) retire(view);
    }

    static void retire(MapView view) {
        terminal(view, new Terminal(view.getCenterX(),view.getCenterZ(),true));
    }

    private static void terminal(MapView view, Terminal marker) {
        boolean installed = false;
        for (MapRenderer renderer : view.getRenderers()) {
            if (!installed && renderer instanceof Terminal old && old.x == marker.x && old.z == marker.z && old.retired == marker.retired) {
                installed = true;
            } else if (renderer instanceof BountyMap || renderer instanceof Terminal) {
                view.removeRenderer(renderer);
            }
        }
        if (!installed) {
            view.setTrackingPosition(false);
            view.setUnlimitedTracking(false);
            view.addRenderer(marker);
        }
    }

    private static final class Terminal extends MapRenderer {
        private final int x,z;
        private final boolean retired;
        Terminal(int x,int z,boolean retired){this.x=x;this.z=z;this.retired=retired;}
        @Override public void render(MapView view,MapCanvas canvas,Player player){
            if(canvas.getCursors().size()!=0)return;
            int scale=1<<view.getScale().ordinal();
            byte dx=(byte)Math.clamp(Math.round(2f*(x-view.getCenterX())/scale),-128,127);
            byte dz=(byte)Math.clamp(Math.round(2f*(z-view.getCenterZ())/scale),-128,127);
            canvas.getCursors().addCursor(new MapCursor(dx,dz,(byte)0,MapCursor.Type.TARGET_POINT,true,
                    Component.text(retired ? "Bounty cancelled" : "Completed encounter")));
        }
    }

    static ItemStack item(MapView view, Hunt hunt) {
        ItemStack map = new ItemStack(Material.FILLED_MAP);
        MapMeta meta = (MapMeta) map.getItemMeta();
        meta.setMapView(view);
        meta.displayName(Component.text(hunt.rank() + "-Rank Bounty Map", hunt.rank().color));
        map.setItemMeta(meta);
        return map;
    }

    static ItemStack contract(Hall hall, Hunt hunt) {
        ItemStack book = new ItemStack(Material.WRITTEN_BOOK);
        BookMeta meta = (BookMeta) book.getItemMeta();
        String rankTitle = hunt.rank() + "-Rank Bounty";
        String title = hunt.rank() + "-Rank • " + hunt.contract().name();
        if (!meta.setTitle(title)) {
            meta.setTitle(rankTitle);
        }
        meta.displayName(Component.text(title, hunt.rank().color).decoration(TextDecoration.ITALIC, false));
        meta.setAuthor(hall.name());
        meta.addPages(Component.text(hunt.rank().name() + "-Rank Bounty").decorate(TextDecoration.BOLD)
                        .append(Component.text("\n\n" + hunt.contract().name() + "\n\n"
                                + (hunt.contract().pack()?"Defeat all "+hunt.contract().count()+" targets.\n\n":"") + hunt.contract().clue())
                                .decoration(TextDecoration.BOLD, false)),
                Component.text("Search area\n\nUse the marker on your bounty map.\nApprox. X " + hunt.x()
                        + ", Z " + hunt.z() + "\n\nReturn to " + hall.name() + "."),
                Component.text("Reward\n\n" + hunt.contract().payout()));
        book.setItemMeta(meta);
        return book;
    }

    @Override
    public void render(MapView view, MapCanvas canvas, Player player) {
        if (!painted.add(canvas)) return;
        for (int degrees = 0; degrees < 360; degrees++) {
            double radians = Math.toRadians(degrees);
            int x = 64 + (int) Math.round(radius * Math.cos(radians));
            int z = 64 + (int) Math.round(radius * Math.sin(radians));
            canvas.setPixelColor(x, z, SEARCH_RING);
        }
        if (canvas.getCursors().size() == 0) {
            canvas.getCursors().addCursor(new MapCursor((byte) 0, (byte) 0, (byte) 0,
                    MapCursor.Type.TARGET_POINT, true, Component.text("Search area")));
        }
    }
}
