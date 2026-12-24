package local.delta.collector;

import java.io.IOException;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

final class SeasonData {
    public final List<Map<String,String>> recipes, aliases;
    private static final Pattern NAME =
        Pattern.compile("[一-鿿A-Za-z0-9 .()（）_·+-]{1,48}");

    private SeasonData(List<Map<String,String>> recipes, List<Map<String,String>> aliases) {
        this.recipes = recipes;
        this.aliases = aliases;
    }

    String[] merge(int station,String[] current){
        if(recipes.get(station).isEmpty())return current;
        Set<String> names=new LinkedHashSet<>(Arrays.asList(current));
        names.addAll(recipes.get(station).keySet());
        return names.toArray(new String[0]);
    }

    private static boolean name(String s) {
        return NAME.matcher(s).matches() && s.codePoints().anyMatch(Character::isLetterOrDigit) && !s.startsWith(" ") && !s.endsWith(" ")
            && !s.contains("  ") && Normalizer.isNormalized(s, Normalizer.Form.NFC);
    }

    private static boolean materials(String s) {
        if (s.isEmpty()) return true;
        String[] items = s.split(",", -1);
        if (items.length > 16) return false;
        Set<String> seen = new HashSet<>();
        for (String item : items) {
            int p = item.indexOf('*');
            if (p < 1 || !item.substring(p + 1).matches("[1-9][0-9]{0,3}")) return false;
            String n = item.substring(0, p);
            if (!name(n) || !seen.add(n)) return false;
        }
        return true;
    }

    private static List<Map<String,String>> read(Map<String,Object> m, String key) throws IOException {
        Object raw = m.getOrDefault(key, Collections.emptyList());
        if (!(raw instanceof List<?>) || ((List<?>) raw).size() > 256) throw new IOException(key);
        List<Map<String,String>> out = new ArrayList<>(4);
        for (int i = 0; i < 4; i++) out.add(new LinkedHashMap<>());
        boolean alias = key.equals("aliases");
        int row = 0;
        for (Object value : (List<?>) raw) {
            String at = key + "[" + row++ + "]";
            // 17 个名称各至多 96 个 UTF-16 单元，加上分隔符和数字。
            if (!(value instanceof String) || ((String) value).length() > 1730) throw new IOException(at);
            String[] f = ((String) value).split("\\|", -1);
            if (f.length != 3 || !f[0].matches("[0-3]") || !name(f[1])
                    || !(alias ? name(f[2]) : materials(f[2]))) throw new IOException(at);
            Map<String,String> station = out.get(f[0].charAt(0) - '0');
            if (station.putIfAbsent(f[1], f[2]) != null) throw new IOException(at);
        }
        out.replaceAll(Collections::unmodifiableMap);
        return Collections.unmodifiableList(out);
    }

    public static SeasonData parse(Map<String,Object> m) throws IOException {
        if (m == null) throw new IOException("输入为空");
        List<Map<String,String>> recipes = read(m, "recipes");
        List<Map<String,String>> aliases = read(m, "aliases");
        for (int i = 0; i < 4; i++) {
            Map<String,String> a = aliases.get(i);
            for (String src : a.keySet()) {
                if (recipes.get(i).containsKey(src)) throw new IOException("别名与配方重名: " + src);
                if(a.containsKey(a.get(src)))throw new IOException("Alias chain");
            }
        }
        return new SeasonData(recipes, aliases);
    }
}
