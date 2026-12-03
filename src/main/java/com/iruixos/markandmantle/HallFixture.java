package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Point;
import com.iruixos.markandmantle.HallBuilder.Facing;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.Rotatable;
import org.bukkit.block.data.type.ChiseledBookshelf;
import org.bukkit.block.data.type.Lantern;
import org.bukkit.block.data.type.Slab;
import org.bukkit.block.data.type.Stairs;

import java.util.List;

record HallFixture(Point position, Material material, BlockFace supportFace, Material support,
               List<String> signLines, boolean facesEntrance) {
    static final byte PLACED = 3; // The retrofit placed this block and owns it for terrain restoration.

    HallFixture(Point position, Material material, BlockFace supportFace, Material support) {
        this(position, material, supportFace, support, List.of());
    }

    HallFixture(Point position, Material material, BlockFace supportFace, Material support, List<String> signLines) {
        this(position, material, supportFace, support, signLines, false);
    }

    // Fixtures are drawn with the entrance facing south. Rotate their wall mounts with the hall.
    BlockFace supportFace(Facing facing) {
        return supportFace.getModY() == 0 ? facing.direction(supportFace.getModX(), -supportFace.getModZ()) : supportFace;
    }

    BlockData blockData(Facing facing) {
        BlockData data = Bukkit.createBlockData(material);
        if (supportFace.getModY() == 0 && data instanceof Directional mounted) {
            mounted.setFacing(supportFace(facing).getOppositeFace());
        } else if (data instanceof Lantern lantern) {
            lantern.setHanging(supportFace == BlockFace.UP);
        } else if (data instanceof Stairs stairs) {
            stairs.setFacing(facing.direction(0, -1));
        } else if (data instanceof Slab slab) {
            slab.setType(Slab.Type.TOP);
        } else if (data instanceof ChiseledBookshelf shelf) {
            shelf.setFacing(facing.direction(0, -1));
        } else if (material == Material.ANVIL && data instanceof Directional anvil) {
            anvil.setFacing(facing.direction(1, 0));
        } else if (data instanceof Rotatable display) {
            display.setRotation(facing.direction(0, facesEntrance ? -1 : 1));
        }
        return data;
    }
}
