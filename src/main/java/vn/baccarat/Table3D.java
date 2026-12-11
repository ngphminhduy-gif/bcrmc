package vn.baccarat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/** Lá bài nằm trên bàn, lật bằng cách thu hẹp rồi mở rộng lại. */
final class Table3D {
    private static final String[] RANKS = {"A","2","3","4","5","6","7","8","9","10","J","Q","K"};
    private static final String[] SUITS = {"♠","♣","♥","♦"};

    private final JavaPlugin plugin;
    private final Map<Integer, TextDisplay> cards = new HashMap<>();
    private final Random random = new Random();

    Table3D(JavaPlugin plugin) { this.plugin = plugin; }

    private Location center() { return plugin.getConfig().getLocation("table"); }

    boolean isNear(Player p) {
        Location c = center();
        return c != null && p.getWorld().equals(c.getWorld()) && p.getLocation().distanceSquared(c) <= 100;
    }

    void clear() {
        cards.values().forEach(TextDisplay::remove);
        cards.clear();
    }

    private static int key(boolean con, int i) { return (con ? 0 : 3) + i; }

    void faceDown(boolean con, int i) {
        Location c = center();
        if (c == null || c.getWorld() == null || !c.getChunk().isLoaded()) return;
        double side = (con ? -1.9 : 0.8) + i * 0.55;
        double yaw = Math.toRadians(c.getYaw());
        Location at = c.clone().add(-Math.cos(yaw) * side, 0, -Math.sin(yaw) * side);
        at.setYaw(c.getYaw() + 180);
        at.setPitch(0);
        TextDisplay display = c.getWorld().spawn(at, TextDisplay.class, d -> {
            d.setPersistent(false); // không để sót lại sau khi khởi động lại
            d.text(Component.text(" ❖ \n ❖ ", NamedTextColor.GOLD));
            d.setBackgroundColor(Color.fromRGB(130, 20, 30));
            d.setTransformation(shape(1.5f, 0f));
        });
        cards.put(key(con, i), display);
    }

    void flip(boolean con, int i, int rank) {
        TextDisplay d = cards.get(key(con, i));
        if (d == null || !d.isValid()) return;
        move(d, shape(0.02f, 0.25f)); // nhấc lên và dựng nghiêng
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (!d.isValid()) return;
            int suit = random.nextInt(4); // chất chỉ để trang trí
            String face = String.format(" %s \n %s ", RANKS[rank - 1], SUITS[suit]);
            d.text(Component.text(face, suit < 2 ? NamedTextColor.BLACK : NamedTextColor.RED));
            d.setBackgroundColor(Color.fromRGB(245, 245, 240));
            move(d, shape(1.5f, 0f)); // hạ xuống mặt ngửa
            d.getWorld().playSound(d.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 1f, 1.2f);
        }, 8L);
    }

    private static void move(TextDisplay d, Transformation to) {
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(7);
        d.setTransformation(to);
    }

    private static Transformation shape(float width, float lift) {
        return new Transformation(new Vector3f(0, lift, 0),
                new AxisAngle4f((float) -Math.PI / 2, 1, 0, 0),
                new Vector3f(width, 1.5f, 1.5f), new AxisAngle4f());
    }
}
