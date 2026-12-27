package com.iruixos.markandmantle;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

/** Main-thread purchases using emeralds, diamonds and their blocks. The completed exchange lives in one player inventory. */
public final class EmeraldPayments {
    private EmeraldPayments() {}

    public enum Result { PURCHASED, INSUFFICIENT_FUNDS, NO_ROOM }

    public static Result purchase(PlayerInventory inventory, EmeraldPrice price, ItemStack goods) {
        if (goods == null || goods.isEmpty() || goods.getAmount() > goods.getMaxStackSize())
            throw new IllegalArgumentException("Expected one stack of goods");
        ItemStack[] storage = inventory.getStorageContents();
        ItemStack[] wallet = Arrays.copyOf(storage, storage.length + 1);
        wallet[storage.length] = inventory.getItemInOffHand();
        var green = payments(wallet, Material.EMERALD, Material.EMERALD_BLOCK, price.total(), goods);
        var blue = payments(wallet, Material.DIAMOND, Material.DIAMOND_BLOCK, price.diamondTotal(), goods);
        if (green.isEmpty() || blue.isEmpty()) return Result.INSUFFICIENT_FUNDS;

        // Try the usual block-first exact payment before alternative mixes or breaking a block.
        for (var emeralds : green) for (var diamonds : blue) {
            var paid = wallet.clone();
            var received = new ArrayList<ItemStack>();
            received.add(goods);
            emeralds.apply(paid, received);
            diamonds.apply(paid, received);
            var after = MarkAndMantle.withRewards(paid, received);
            if (after != null) return commit(inventory, wallet, after);
        }
        return Result.NO_ROOM;
    }

    private record Payment(Coins blocks, int used, Coins loose, int singles, int change) {
        void apply(ItemStack[] paid, List<ItemStack> received) {
            blocks.take(paid, used);
            loose.take(paid, singles);
            if (change > 0) received.add(ItemStack.of(loose.unit.getType(), change));
        }
    }

    private static List<Payment> payments(ItemStack[] wallet, Material unit, Material block, int cost, ItemStack goods) {
        var loose = new Coins(wallet, unit);
        var blocks = new Coins(wallet, block);
        if (blocks.total * 9 + loose.total < cost) return List.of();

        // Exact mixes differ only in space left for rewards. Keep the first and the most spacious.
        // Scoring each currency independently avoids trying every pair of mixes in a full inventory.
        var options = new ArrayList<Payment>(3);
        int fewest = Math.max(0, Math.ceilDiv(cost - loose.total, 9));
        int most = Math.min(blocks.total, cost / 9);
        int best = most, space = Integer.MIN_VALUE;
        int blockReward = goods.isSimilar(blocks.unit) ? goods.getAmount() : 0;
        int looseReward = goods.isSimilar(loose.unit) ? goods.getAmount() : 0;
        for (int used = most; used >= fewest; used--) {
            int singles = cost - used * 9;
            int score = blocks.space(used, blockReward) + loose.space(singles, looseReward);
            if (score > space) {
                best = used;
                space = score;
            }
        }
        if (most >= fewest) options.add(new Payment(blocks, most, loose, cost - most * 9, 0));
        if (best != most) options.add(new Payment(blocks, best, loose, cost - best * 9, 0));
        int rounded = Math.ceilDiv(cost, 9);
        if (rounded * 9 > cost && blocks.total >= rounded)
            options.add(new Payment(blocks, rounded, loose, 0, rounded * 9 - cost));
        return options;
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
        final ItemStack unit;
        final int[] spent;
        int total;

        Coins(ItemStack[] wallet, Material currency) {
            unit = ItemStack.of(currency);
            for (int i = 0; i < wallet.length; i++) {
                ItemStack item = wallet[i];
                if (item != null && !item.isEmpty() && item.getType() == currency && item.isSimilar(unit)) {
                    slots.add(i);
                    total += item.getAmount();
                }
            }
            slots.sort(Comparator.comparingInt(i -> wallet[i].getAmount()));
            spent = new int[slots.size() + 1];
            for (int i = 0; i < slots.size(); i++) spent[i + 1] = spent[i] + wallet[slots.get(i)].getAmount();
        }

        int space(int amount, int reward) {
            int index = Arrays.binarySearch(spent, amount);
            int freed = index >= 0 ? index : -index - 2;
            int room = (slots.size() - freed) * 64 - (total - amount);
            return reward > room ? freed - 1 : freed;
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
