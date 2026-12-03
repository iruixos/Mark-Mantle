package com.iruixos.markandmantle;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

/** Main-thread purchases using loose emeralds or blocks. The completed exchange lives in one player inventory. */
public final class EmeraldPayments {
    private EmeraldPayments() {}

    public enum Result { PURCHASED, INSUFFICIENT_FUNDS, NO_ROOM }

    public static Result purchase(PlayerInventory inventory, EmeraldPrice price, ItemStack goods) {
        if (goods == null || goods.isEmpty() || goods.getAmount() > goods.getMaxStackSize())
            throw new IllegalArgumentException("Expected one stack of goods");
        ItemStack[] storage = inventory.getStorageContents();
        ItemStack[] wallet = Arrays.copyOf(storage, storage.length + 1);
        wallet[storage.length] = inventory.getItemInOffHand();
        var loose = new Coins(wallet, Material.EMERALD);
        var blocks = new Coins(wallet, Material.EMERALD_BLOCK);
        int cost = price.total();
        if ((long) blocks.total * EmeraldPrice.BLOCK_VALUE + loose.total < cost) return Result.INSUFFICIENT_FUNDS;

        // Prefer exact payment. Alternative mixes can free a slot when the inventory is full.
        int largestExact = Math.min(blocks.total, cost / EmeraldPrice.BLOCK_VALUE);
        int fewestBlocks = Math.max(0, Math.ceilDiv(cost - loose.total, EmeraldPrice.BLOCK_VALUE));
        for (int used = largestExact; used >= fewestBlocks; used--) {
            int singles = cost - used * EmeraldPrice.BLOCK_VALUE;
            var after = exchange(wallet, blocks, used, loose, singles, goods, 0);
            if (after != null) return commit(inventory, wallet, after);
        }
        int roundedUp = Math.ceilDiv(cost, EmeraldPrice.BLOCK_VALUE);
        int change = roundedUp * EmeraldPrice.BLOCK_VALUE - cost;
        if (change > 0 && blocks.total >= roundedUp) {
            var after = exchange(wallet, blocks, roundedUp, loose, 0, goods, change);
            if (after != null) return commit(inventory, wallet, after);
        }
        return Result.NO_ROOM;
    }

    private static ItemStack[] exchange(ItemStack[] wallet, Coins blocks, int blockCount, Coins loose, int singles,
                                        ItemStack goods, int change) {
        var paid = wallet.clone();
        blocks.take(paid, blockCount);
        loose.take(paid, singles);
        var received = change == 0 ? List.of(goods) : List.of(goods, ItemStack.of(Material.EMERALD, change));
        return MarkAndMantle.withRewards(paid, received);
    }

    private static Result commit(PlayerInventory inventory, ItemStack[] before, ItemStack[] after) {
        int offhand = after.length - 1;
        // All capacity checks happened on copies. Touch only the slots participating in the exchange.
        int slot = 0;
        try {
            for (; slot <= offhand; slot++) {
                if (!Objects.equals(before[slot], after[slot])) write(inventory, slot, offhand, after[slot]);
            }
        } catch (RuntimeException failure) {
            for (int i = Math.min(slot, offhand); i >= 0; i--) {
                if (Objects.equals(before[i], after[i])) continue;
                try {
                    write(inventory, i, offhand, before[i]);
                } catch (RuntimeException rollbackFailure) {
                    if (rollbackFailure != failure) failure.addSuppressed(rollbackFailure);
                }
            }
            throw failure;
        }
        return Result.PURCHASED;
    }

    private static void write(PlayerInventory inventory, int slot, int offhand, ItemStack item) {
        if (slot == offhand) inventory.setItemInOffHand(item);
        else inventory.setItem(slot, item);
    }

    private static final class Coins {
        final List<Integer> slots = new ArrayList<>();
        int total;

        Coins(ItemStack[] wallet, Material currency) {
            for (int i = 0; i < wallet.length; i++) {
                ItemStack item = wallet[i];
                if (item != null && !item.isEmpty() && item.getType() == currency) {
                    slots.add(i);
                    total += item.getAmount();
                }
            }
            slots.sort(Comparator.comparingInt(i -> wallet[i].getAmount()));
        }

        void take(ItemStack[] wallet, int amount) {
            for (int slot : slots) {
                if (amount == 0) break;
                ItemStack stack = wallet[slot];
                int spent = Math.min(amount, stack.getAmount());
                wallet[slot] = spent == stack.getAmount() ? null : stack.asQuantity(stack.getAmount() - spent);
                amount -= spent;
            }
        }
    }
}
