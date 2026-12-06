import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.TreeMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Deterministic stratified selection for a bounded human QA review queue. */
public final class ReviewSample {
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.:-]{0,127}");
    private record Item(String id, String category, String rank) {}
    private record Selected(Item item, String reason) {}
    private static final Comparator<Item> RANK =
        Comparator.comparing(Item::rank).thenComparing(Item::id);

    public static void main(String[] args) {
        if (args.length == 1 && (args[0].equals("--help") || args[0].equals("-h"))) {
            System.out.println("Usage: java ReviewSample.java RECORDS.tsv MINIMA.tsv BUDGET SEED");
            return;
        }
        try {
            if (args.length != 4) {
                throw new IllegalArgumentException(
                    "usage: java ReviewSample.java RECORDS.tsv MINIMA.tsv BUDGET SEED");
            }
            int budget = number(args[2], "budget");
            String seed = token(args[3], "seed");
            var items = readItems(Path.of(args[0]), seed);
            var minima = readMinima(Path.of(args[1]));
            var selection = plan(items, minima, budget);
            System.out.println("id\tcategory\treason\tsha256_rank");
            for (var row : selection) {
                var item = row.item();
                System.out.printf("%s\t%s\t%s\t%s%n",
                    item.id(), item.category(), row.reason(), item.rank());
            }
        } catch (IOException | IllegalArgumentException ex) {
            System.err.println("review-sample: " + ex.getMessage());
            System.exit(2);
        }
    }

    private static List<Item> readItems(Path path, String seed) throws IOException {
        var result = new ArrayList<Item>();
        var ids = new HashSet<String>();
        var md = sha256();
        var rows = rows(path, "id\tcategory");
        for (int n = 1; n < rows.size(); n++) {
            var cells = pair(path, rows.get(n), n + 1);
            String where = path + ":" + (n + 1);
            String id = token(cells[0], where + " record ID");
            String category = token(cells[1], where + " category");
            if (!ids.add(id)) {
                throw new IllegalArgumentException(where + " duplicate record ID: " + id);
            }
            byte[] data = ("review-sample-v1\0" + seed + "\0" + id)
                .getBytes(StandardCharsets.UTF_8);
            result.add(new Item(id, category, HexFormat.of().formatHex(md.digest(data))));
        }
        return result;
    }

    private static TreeMap<String, Integer> readMinima(Path path) throws IOException {
        var minima = new TreeMap<String, Integer>();
        var rows = rows(path, "category\tminimum");
        for (int n = 1; n < rows.size(); n++) {
            var cells = pair(path, rows.get(n), n + 1);
            String where = path + ":" + (n + 1);
            String category = token(cells[0], where + " category");
            if (minima.putIfAbsent(category, number(cells[1], where + " minimum")) != null) {
                throw new IllegalArgumentException(where + " duplicate minimum for: " + category);
            }
        }
        return minima;
    }

    private static List<Selected> plan(
        List<Item> items, TreeMap<String, Integer> minima, int budget
    ) {
        var groups = new TreeMap<String, List<Item>>();
        for (var item : items) {
            groups.computeIfAbsent(item.category(), k -> new ArrayList<>()).add(item);
        }
        long total = 0;
        for (var entry : minima.entrySet()) {
            String cat = entry.getKey();
            if (!groups.containsKey(cat)) {
                throw new IllegalArgumentException("minimum names an unknown category: " + cat);
            }
            int count = groups.get(cat).size();
            if (entry.getValue() > count) {
                throw new IllegalArgumentException("minimum for " + cat + " is " + entry.getValue()
                    + ", but only " + count + " records are available");
            }
            total += entry.getValue();
        }
        if (total > budget) {
            throw new IllegalArgumentException("minima total " + total + " exceeds budget " + budget);
        }
        if (budget > items.size()) {
            throw new IllegalArgumentException("budget " + budget + " exceeds " + items.size()
                + " available records");
        }

        var selection = new ArrayList<Selected>();
        Set<String> taken = new HashSet<>();
        for (var entry : minima.entrySet()) {
            var pool = groups.get(entry.getKey());
            pool.sort(RANK);
            for (int i = 0; i < entry.getValue(); i++) {
                var item = pool.get(i);
                selection.add(new Selected(item, "minimum"));
                taken.add(item.id());
            }
        }
        items.sort(RANK);
        for (var item : items) {
            if (selection.size() == budget) break;
            if (taken.add(item.id())) selection.add(new Selected(item, "fill"));
        }
        return selection;
    }

    private static List<String> rows(Path path, String header) throws IOException {
        var rows = Files.readAllLines(path, StandardCharsets.UTF_8);
        if (rows.isEmpty() || !rows.getFirst().equals(header)) {
            throw new IllegalArgumentException(path + ":1 expected header " + header.replace("\t", " <TAB> "));
        }
        return rows;
    }

    private static String[] pair(Path path, String line, int n) {
        var cells = line.split("\t", -1);
        if (cells.length != 2) {
            throw new IllegalArgumentException(path + ":" + n + " expected exactly two tab-separated fields");
        }
        return cells;
    }

    private static String token(String value, String field) {
        if (!TOKEN.matcher(value).matches()) {
            throw new IllegalArgumentException(field + " must match " + TOKEN);
        }
        return value;
    }

    private static int number(String value, String field) {
        try {
            if (!value.matches("[0-9]{1,10}")) throw new NumberFormatException();
            return Integer.parseInt(value);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(field + " must be a nonnegative 32-bit integer");
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Java runtime lacks required SHA-256", ex);
        }
    }
}
