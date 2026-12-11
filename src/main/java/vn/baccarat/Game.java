package vn.baccarat;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntSupplier;

/** Luật Punto Banco. Mỗi lá là số 1..13, bộ bài vô hạn. */
public final class Game {
    public final List<Integer> player = new ArrayList<>();
    public final List<Integer> banker = new ArrayList<>();

    public Game(IntSupplier deck) {
        player.add(deck.getAsInt()); banker.add(deck.getAsInt());
        player.add(deck.getAsInt()); banker.add(deck.getAsInt());
        if (total(player) >= 8 || total(banker) >= 8) return; // bài tự nhiên

        int third = -1;
        if (total(player) <= 5) {
            int card = deck.getAsInt();
            player.add(card);
            third = value(card);
        }
        if (bankerDraws(total(banker), third)) banker.add(deck.getAsInt());
    }

    static boolean bankerDraws(int b, int third) {
        if (third < 0) return b <= 5; // con không rút
        return switch (b) {
            case 0, 1, 2 -> true;
            case 3 -> third != 8;
            case 4 -> third >= 2 && third <= 7;
            case 5 -> third >= 4 && third <= 7;
            case 6 -> third == 6 || third == 7;
            default -> false;
        };
    }

    static int value(int card) { return card >= 10 ? 0 : card; }

    public static int total(List<Integer> hand) {
        return hand.stream().mapToInt(Game::value).sum() % 10;
    }

    /** "con", "cai" hoặc "hoa" */
    public String winner() {
        int p = total(player), b = total(banker);
        return p > b ? "con" : b > p ? "cai" : "hoa";
    }

    public static String show(List<Integer> hand) {
        String[] n = {"A","2","3","4","5","6","7","8","9","10","J","Q","K"};
        return String.join(" ", hand.stream().map(c -> "[" + n[c - 1] + "]").toList());
    }
}
