package vn.baccarat;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Particle;
import org.bukkit.Sound;
import java.io.IOException;
import java.nio.file.*;
import java.time.Duration;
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
    /** Mỗi dòng: phiên,cửa thắng,điểm con,điểm cái,tổng cược,tổng trả */
    private final List<String[]> history = new ArrayList<>();
    private final BossBar bar = BossBar.bossBar(Component.empty(), 1f, BossBar.Color.YELLOW, BossBar.Overlay.PROGRESS);
    private final Table3D table3d = new Table3D(this);
    private Economy economy;
    private int session = 1, timeLeft;

    /** Đánh dấu menu của plugin. */
    private static final class Menu implements InventoryHolder {
        Inventory inventory;
        int page = -1; // -1 = bàn cược, >= 0 = trang lịch sử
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
        loadHistory();
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, this::tick, 20L, 20L);
    }

    @Override
    public void onDisable() { // hoàn cược của phiên chưa mở
        table3d.clear();
        Bukkit.getOnlinePlayers().forEach(p -> p.hideBossBar(bar));
        bets.forEach((id, m) -> m.values().forEach(
                v -> economy.depositPlayer(Bukkit.getOfflinePlayer(id), v)));
        bets.clear();
    }

    private void tick() {
        if (Bukkit.getOnlinePlayers().isEmpty() && bets.isEmpty()) return;
        int length = Math.max(20, getConfig().getInt("session-seconds", 30));
        if (--timeLeft <= 0) {
            settle();
            session++;
            timeLeft = length;
        }
        bar.name(text("§6Baccarat #" + session + " §f- còn " + timeLeft + "s"));
        bar.progress(Math.max(0f, Math.min(1f, (float) timeLeft / length)));
        for (Player p : Bukkit.getOnlinePlayers()) {
            boolean viewing = p.getOpenInventory().getTopInventory().getHolder() instanceof Menu;
            boolean betting = bets.containsKey(p.getUniqueId());
            if (viewing || betting) p.showBossBar(bar); else p.hideBossBar(bar);
            if (betting && timeLeft <= 5) p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 1f);
            if (viewing && p.getOpenInventory().getTopInventory().getHolder() instanceof Menu menu) {
                if (menu.page == -1) draw(p, menu.inventory);
            }
        }
    }

    private void settle() {
        Game game = new Game(() -> random.nextInt(13) + 1);
        String win = game.winner();
        long totalBet = 0;
        double totalPaid = 0;
        Map<UUID, Double> results = new HashMap<>();

        for (var player : bets.entrySet()) {
            double pay = 0;
            long stake = 0;
            for (var e : player.getValue().entrySet()) {
                stake += e.getValue();
                if (e.getKey().equals(win)) pay += e.getValue() * getConfig().getDouble("payout." + win);
                else if (win.equals("hoa")) pay += e.getValue();
            }
            if (pay > 0 && !economy.depositPlayer(Bukkit.getOfflinePlayer(player.getKey()), pay).transactionSuccess()) {
                getLogger().severe("Trả thưởng lỗi: " + player.getKey() + " " + pay);
                pay = 0;
            }
            totalBet += stake;
            totalPaid += pay;
            results.put(player.getKey(), pay - stake);
        }
        bets.clear();
        record(new String[]{String.valueOf(session), win, String.valueOf(Game.total(game.player)),
                String.valueOf(Game.total(game.banker)), String.valueOf(totalBet),
                String.valueOf(Math.round(totalPaid))});
        reveal(game, results);
    }

    /** Hiệu ứng lật từng lá, rồi công bố. Tiền đã được trả trước đó. */
    private void reveal(Game game, Map<UUID, Double> results) {
        Set<UUID> watchers = new HashSet<>(results.keySet());
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getOpenInventory().getTopInventory().getHolder() instanceof Menu) watchers.add(p.getUniqueId());
        }
        Menu table = new Menu();
        table.page = -2;
        table.inventory = Bukkit.createInventory(table, 27, text("§4§lLẬT BÀI"));
        Inventory inv = table.inventory;
        inv.setItem(4, item(Material.NETHER_STAR, "§e§lVS"));
        inv.setItem(2, item(Material.BLUE_WOOL, "§b§lCON: ?"));
        inv.setItem(6, item(Material.RED_WOOL, "§c§lCÁI: ?"));
        for (int i = 0; i < 2; i++) { // úp 2 lá đầu mỗi bên
            inv.setItem(10 + i, item(Material.MAP, "§7Lá úp"));
            inv.setItem(14 + i, item(Material.MAP, "§7Lá úp"));
        }
        watchers.forEach(id -> {
            Player p = Bukkit.getPlayer(id);
            if (p == null) return;
            if (!table3d.isNear(p)) p.openInventory(inv);
            else if (p.getOpenInventory().getTopInventory().getHolder() instanceof Menu) p.closeInventory();
        });
        table3d.clear();
        for (int i = 0; i < 2; i++) {
            table3d.faceDown(true, i);
            table3d.faceDown(false, i);
        }

        List<Integer> con = game.player, cai = game.banker;
        long delay = 30L;
        for (int i = 0; i < 3; i++) { // lật xen kẽ: Con rồi Cái
            for (boolean isCon : new boolean[]{true, false}) {
                List<Integer> hand = isCon ? con : cai;
                if (i >= hand.size()) continue;
                int index = i;
                int slot = (isCon ? 10 : 14) + i;
                if (i == 2) { // lá thứ ba: hiện lá úp trước cho hồi hộp
                    getServer().getScheduler().runTaskLater(this,
                            () -> {
                        inv.setItem(slot, item(Material.MAP, "§e§lRút thêm..."));
                        table3d.faceDown(isCon, index);
                    }, delay);
                    delay += 30L;
                }
                getServer().getScheduler().runTaskLater(this, () -> {
                    String side = isCon ? "§b§lCON" : "§c§lCÁI";
                    String card = Game.show(hand.subList(index, index + 1));
                    inv.setItem(slot, item(Material.PAPER, side + " " + card));
                    table3d.flip(isCon, index, hand.get(index));
                    inv.setItem(isCon ? 2 : 6, item(isCon ? Material.BLUE_WOOL : Material.RED_WOOL,
                            side + ": " + Game.total(hand.subList(0, index + 1)) + " điểm"));
                    String shownCon = Game.show(con.subList(0, Math.min(con.size(), isCon ? index + 1 : index + 1)));
                    String shownCai = Game.show(cai.subList(0, Math.min(cai.size(), isCon ? index : index + 1)));
                    watchers.forEach(id -> {
                        Player p = Bukkit.getPlayer(id);
                        if (p == null) return;
                        if (!table3d.isNear(p)) show(p, "§eĐang lật bài", "§bCON " + shownCon + " §f| §cCÁI " + shownCai);
                        p.playSound(p.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 1f, 1f);
                    });
                }, delay);
                delay += 30L;
            }
        }

        getServer().getScheduler().runTaskLater(this, () -> watchers.forEach(id -> {
            Player p = Bukkit.getPlayer(id);
            if (p == null) return;
            String win = game.winner();
            String name = win.equals("con") ? "§b§lCON THẮNG" : win.equals("cai") ? "§c§lCÁI THẮNG" : "§a§lHÒA";
            double net = results.getOrDefault(id, 0.0);
            String money = net > 0 ? "§a+" + economy.format(net) : net < 0 ? "§c-" + economy.format(-net) : "";
            show(p, name, "§f" + Game.total(game.player) + " - " + Game.total(game.banker) + "  " + money);
            p.sendMessage(name + " §f" + Game.total(game.player) + " - " + Game.total(game.banker) + " " + money);
            if (net > 0) {
                p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1f);
                p.spawnParticle(Particle.HAPPY_VILLAGER, p.getLocation().add(0, 1, 0), 40, 0.6, 0.8, 0.6);
            } else if (net < 0) {
                p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
            }
        }), delay);
    }

    private void show(Player p, String title, String sub) {
        p.showTitle(Title.title(text(title), text(sub),
                Title.Times.times(Duration.ZERO, Duration.ofSeconds(2), Duration.ofMillis(300))));
    }

    private void loadHistory() {
        Path file = getDataFolder().toPath().resolve("history.csv");
        if (!Files.exists(file)) return;
        try {
            for (String line : Files.readAllLines(file)) {
                String[] row = line.split(",");
                if (row.length == 6) history.add(row);
            }
            if (!history.isEmpty()) session = Integer.parseInt(history.get(history.size() - 1)[0]) + 1;
        } catch (IOException | NumberFormatException e) {
            getLogger().warning("Không đọc được lịch sử: " + e.getMessage());
        }
    }

    private void record(String[] row) {
        history.add(row);
        try {
            Files.writeString(getDataFolder().toPath().resolve("history.csv"), String.join(",", row) + "\n",
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            getLogger().warning("Không lưu được lịch sử: " + e.getMessage());
        }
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
            openTable(p);
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("setban") && p.hasPermission("baccarat.admin")) {
            var block = p.getTargetBlockExact(5);
            if (block == null) {
                p.sendMessage("§cHãy nhìn vào mặt bàn (cách tối đa 5 block).");
                return true;
            }
            var at = block.getLocation().add(0.5, 1.02, 0.5);
            at.setYaw(Math.round(p.getLocation().getYaw() / 90f) * 90f);
            table3d.clear();
            getConfig().set("table", at);
            saveConfig();
            p.sendMessage("§aĐã đặt bàn baccarat.");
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
        inv.setItem(0, item(Material.BOOK, "§fLịch sử", stats(), "§7Bấm để xem tất cả"));
        inv.setItem(2, side(p, Material.BLUE_WOOL, "§b§lCON", "con"));
        inv.setItem(4, side(p, Material.LIME_WOOL, "§a§lHÒA", "hoa"));
        inv.setItem(6, side(p, Material.RED_WOOL, "§c§lCÁI", "cai"));
        inv.setItem(7, item(Material.CLOCK, "§ePhiên #" + session + " - còn " + timeLeft + "s", recent()));
        inv.setItem(8, item(Material.GOLD_INGOT, "§6Mức cược: " + CHIPS[chip.getOrDefault(p.getUniqueId(), 0)], "§7Bấm để đổi"));
    }

    private String stats() {
        long con = history.stream().filter(r -> r[1].equals("con")).count();
        long cai = history.stream().filter(r -> r[1].equals("cai")).count();
        return "§bCon thắng: " + con + " §cCái thắng: " + cai + " §aHòa: " + (history.size() - con - cai);
    }

    private String recent() {
        StringBuilder out = new StringBuilder();
        for (String[] r : history.subList(Math.max(0, history.size() - 12), history.size())) {
            out.append(r[1].equals("con") ? "§bC " : r[1].equals("cai") ? "§cB " : "§aH ");
        }
        return out.toString();
    }

    private void openHistory(Player p, int page) {
        Menu menu = new Menu();
        menu.page = page;
        menu.inventory = Bukkit.createInventory(menu, 54, text("§4Lịch sử - trang " + (page + 1)));
        int start = history.size() - 1 - page * 45; // mới nhất trước
        for (int i = 0; i < 45 && start - i >= 0; i++) {
            String[] r = history.get(start - i);
            Material m = r[1].equals("con") ? Material.BLUE_WOOL : r[1].equals("cai") ? Material.RED_WOOL : Material.LIME_WOOL;
            String name = r[1].equals("con") ? "§bCon thắng" : r[1].equals("cai") ? "§cCái thắng" : "§aHòa";
            menu.inventory.setItem(i, item(m, "§f#" + r[0] + " " + name, "§7Con " + r[2] + " - Cái " + r[3],
                    "§7Tổng cược: " + r[4], "§7Tổng trả: " + r[5]));
        }
        if (page > 0) menu.inventory.setItem(45, item(Material.ARROW, "§fTrang mới hơn"));
        menu.inventory.setItem(49, item(Material.BOOK, "§fThống kê", stats()));
        menu.inventory.setItem(48, item(Material.BARRIER, "§cVề bàn cược"));
        if ((page + 1) * 45 < history.size()) menu.inventory.setItem(53, item(Material.ARROW, "§fTrang cũ hơn"));
        p.openInventory(menu.inventory);
    }

    private void openTable(Player p) {
        Menu menu = new Menu();
        menu.inventory = Bukkit.createInventory(menu, 9, text("§4§lBACCARAT"));
        draw(p, menu.inventory);
        p.openInventory(menu.inventory);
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
        if (menu.page == -2) return; // bàn lật bài chỉ để xem
        int slot = e.getSlot();
        if (menu.page >= 0) { // đang xem lịch sử; mở menu mới ở tick sau
            getServer().getScheduler().runTask(this, () -> {
                if (slot == 45 && menu.page > 0) openHistory(p, menu.page - 1);
                else if (slot == 53 && (menu.page + 1) * 45 < history.size()) openHistory(p, menu.page + 1);
                else if (slot == 48) openTable(p);
            });
            return;
        }
        long amount = CHIPS[chip.getOrDefault(p.getUniqueId(), 0)];
        switch (slot) {
            case 0 -> { getServer().getScheduler().runTask(this, () -> openHistory(p, 0)); return; }
            case 2 -> bet(p, "con", amount);
            case 4 -> bet(p, "hoa", amount);
            case 6 -> bet(p, "cai", amount);
            case 8 -> chip.merge(p.getUniqueId(), 1, (a, b) -> (a + 1) % CHIPS.length);
            default -> { return; }
        }
        p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1f);
        draw(p, menu.inventory);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }
}
