package vn.baccarat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.security.SecureRandom;
import java.util.*;

public final class BaccaratPlugin extends JavaPlugin implements Listener {
    private static final List<String> SIDES = List.of("con", "cai", "hoa");
    private static final long[] CHIPS = {100, 500, 1000, 5000};

    private final SecureRandom random = new SecureRandom();
    private final Map<UUID, Map<String, Long>> bets = new HashMap<>();
    private final Map<UUID, Integer> chip = new HashMap<>();
    private final Deque<String> history = new ArrayDeque<>();
    private Economy economy;
    private int session = 1, timeLeft;
    private String last = "§7Chưa có";

    /** Đánh dấu menu của plugin. */
    private static final class Menu implements InventoryHolder {
        Inventory inventory;
        public Inventory getInventory() { return inventory; }
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        RegisteredServiceProvider<Economy> rsp =
                getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp == null) {
            getLogger().severe("Không tìm thấy plugin kinh tế.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        economy = rsp.getProvider();
        timeLeft = getConfig().getInt("session-seconds", 30);
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, this::tick, 20L, 20L);
    }

    @Override
    public void onDisable() { // hoàn cược của phiên chưa mở
        bets.forEach((id, m) -> m.values().forEach(
                v -> economy.depositPlayer(Bukkit.getOfflinePlayer(id), v)));
        bets.clear();
    }

    private void tick() {
        if (--timeLeft <= 0) {
            settle();
            session++;
            timeLeft = getConfig().getInt("session-seconds", 30);
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getOpenInventory().getTopInventory().getHolder() instanceof Menu menu) draw(p, menu.inventory);
        }
    }

    private void settle() {
        Game game = new Game(() -> random.nextInt(13) + 1);
        String win = game.winner();
        last = "§bCon " + Game.show(game.player) + " = " + Game.total(game.player)
                + " §f| §cCái " + Game.show(game.banker) + " = " + Game.total(game.banker);
        history.addLast(win.equals("con") ? "§bC" : win.equals("cai") ? "§cB" : "§aH");
        if (history.size() > 12) history.removeFirst();

        bets.forEach((id, m) -> {
            double pay = 0;
            for (var e : m.entrySet()) {
                if (e.getKey().equals(win)) pay += e.getValue() * getConfig().getDouble("payout." + win);
                else if (win.equals("hoa")) pay += e.getValue();
            }
            if (pay > 0 && !economy.depositPlayer(Bukkit.getOfflinePlayer(id), pay).transactionSuccess()) {
                getLogger().severe("Trả thưởng lỗi: " + id + " " + pay);
            }
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                p.sendMessage("§6Phiên #" + session + ": " + last);
                p.sendMessage("§eBạn nhận lại: " + economy.format(pay));
            }
        });
        bets.clear();
    }

    private void bet(Player p, String side, long amount) {
        long min = getConfig().getLong("min-bet"), max = getConfig().getLong("max-bet");
        long old = bets.getOrDefault(p.getUniqueId(), Map.of()).getOrDefault(side, 0L);
        if (timeLeft <= 3) p.sendMessage("§cĐã khóa cược, chờ phiên sau.");
        else if (amount < min || amount > max - old) p.sendMessage("§cMỗi cửa cược từ " + min + ", tổng tối đa " + max + ".");
        else if (!economy.has(p, amount) || !economy.withdrawPlayer(p, amount).transactionSuccess()) p.sendMessage("§cBạn không đủ tiền.");
        else {
            bets.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>()).merge(side, amount, Long::sum);
            p.sendMessage("§aĐã cược " + amount + " vào " + side + ".");
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) return true;
        if (args.length == 0) {
            Menu menu = new Menu();
            menu.inventory = Bukkit.createInventory(menu, 27, text("§4§lBACCARAT"));
            draw(p, menu.inventory);
            p.openInventory(menu.inventory);
            return true;
        }
        if (args.length != 2 || !SIDES.contains(args[0].toLowerCase())) return false;
        try {
            bet(p, args[0].toLowerCase(), Long.parseLong(args[1]));
        } catch (NumberFormatException e) {
            p.sendMessage("§cTiền cược phải là số nguyên.");
        }
        return true;
    }

    private void draw(Player p, Inventory inv) {
        inv.setItem(4, item(Material.CLOCK, "§ePhiên #" + session + " - còn " + timeLeft + "s"));
        inv.setItem(11, side(p, Material.BLUE_WOOL, "§b§lCON", "con"));
        inv.setItem(13, side(p, Material.LIME_WOOL, "§a§lHÒA", "hoa"));
        inv.setItem(15, side(p, Material.RED_WOOL, "§c§lCÁI", "cai"));
        inv.setItem(20, item(Material.GOLD_INGOT, "§6Mức cược: " + CHIPS[chip.getOrDefault(p.getUniqueId(), 0)], "§7Bấm để đổi"));
        inv.setItem(22, item(Material.PAPER, "§fKết quả trước", last));
        inv.setItem(24, item(Material.BOOK, "§fLịch sử", String.join(" ", history)));
    }

    private ItemStack side(Player p, Material m, String name, String side) {
        long total = bets.values().stream().mapToLong(b -> b.getOrDefault(side, 0L)).sum();
        long mine = bets.getOrDefault(p.getUniqueId(), Map.of()).getOrDefault(side, 0L);
        return item(m, name + " §7x" + getConfig().getDouble("payout." + side),
                "§7Tổng cược: " + total, "§7Bạn cược: " + mine);
    }

    private static Component text(String s) { return LegacyComponentSerializer.legacySection().deserialize(s); }

    private static ItemStack item(Material m, String name, String... lore) {
        ItemStack stack = new ItemStack(m);
        var meta = stack.getItemMeta();
        meta.displayName(text(name));
        meta.lore(Arrays.stream(lore).map(BaccaratPlugin::text).toList());
        stack.setItemMeta(meta);
        return stack;
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Menu menu)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != menu.inventory) return;
        long amount = CHIPS[chip.getOrDefault(p.getUniqueId(), 0)];
        switch (e.getSlot()) {
            case 11 -> bet(p, "con", amount);
            case 13 -> bet(p, "hoa", amount);
            case 15 -> bet(p, "cai", amount);
            case 20 -> chip.merge(p.getUniqueId(), 1, (a, b) -> (a + 1) % CHIPS.length);
            default -> { return; }
        }
        draw(p, menu.inventory);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }
}
