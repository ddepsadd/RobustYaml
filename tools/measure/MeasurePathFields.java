import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the path-field rule adds, read from the shipped {@code RobustDataFieldIndex.index}: the names
 * every datafield declares as a path ({@code ResPath}, collections of it, and the scalar forms of
 * {@code SoundSpecifier} and {@code SpriteSpecifier}) and nothing declares otherwise, then every value
 * under those names in the prototypes, resolved the way {@code ResPathSerializer.Validate} does —
 * rooted from the resources, a relative one from {@code /Textures}, an {@code .rsi} by its
 * {@code meta.json}.
 *
 * <p>The guard is <b>UNRESOLVED</b> on the new names: the linter fails CI on each, so a passing
 * checkout has none, and one here means the rule took a name it should not have.
 */
public final class MeasurePathFields {
    private static final Set<String> KNOWN = Set.of("sprite", "rsiPath", "path", "sound", "texturePath");

    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        Path root = Paths.get(args[0]);
        Object index = MeasureReferences.companion("RobustDataFieldIndex");
        Method indexer = index.getClass().getMethod("index", CharSequence.class);

        Set<String> path = new HashSet<>(), notPath = new HashSet<>();
        for (Path file : MeasureHoles.sources(root, ".cs")) {
            String text = MeasureHoles.read(file);
            if (text == null) continue;
            for (String key : ((Map<String, String>) indexer.invoke(index, text)).keySet()) {
                if (key.startsWith("pathField:")) path.add(key.substring(10));
                else if (key.startsWith("notPathField:")) notPath.add(key.substring(13));
            }
        }
        Set<String> accepted = new HashSet<>(path);
        accepted.removeAll(notPath);
        Set<String> rejected = new HashSet<>(path);
        rejected.retainAll(notPath);
        Set<String> added = new HashSet<>(accepted);
        added.removeAll(KNOWN);

        List<Path> resources = new ArrayList<>();
        for (Path r : List.of(root.resolve("Resources"), root.resolve("RobustToolbox").resolve("Resources"))) {
            if (Files.isDirectory(r)) resources.add(r);
        }
        Map<String, int[]> byKey = new TreeMap<>();
        List<String> unresolved = new ArrayList<>();
        Pattern line = Pattern.compile("^\\s*(?:-\\s+)?(\\w+)\\s*:\\s*\"?([^\\s\"#{}\\[\\]]+)\"?\\s*(?:#.*)?$");
        for (Path file : MeasureHoles.prototypes(root)) {
            String text = MeasureHoles.read(file);
            if (text == null) continue;
            String[] lines = text.split("\n", -1);
            for (int i = 0; i < lines.length; i++) {
                Matcher m = line.matcher(lines[i].replace("\r", ""));
                if (!m.matches() || !added.contains(m.group(1))) continue;
                String value = m.group(2);
                if (value.equals("null") || !value.contains("/") && !value.contains(".")) continue;
                int[] counts = byKey.computeIfAbsent(m.group(1), k -> new int[2]);
                counts[0]++;
                if (!resolves(resources, value)) {
                    counts[1]++;
                    unresolved.add(m.group(1) + ": " + value + " in " + root.relativize(file) + ":" + (i + 1));
                }
            }
        }

        System.out.println("path names: " + path.size() + ", accepted: " + accepted.size() + ", rejected as ambiguous: " + rejected.size() + " " + new TreeMap<>(Map.of("", rejected)).get(""));
        System.out.println("new names: " + added.size());
        byKey.forEach((key, c) -> System.out.println("   " + key + ": " + c[0] + " values, " + c[1] + " unresolved"));
        System.out.println("UNRESOLVED: " + unresolved.size());
        for (int i = 0; i < Math.min(30, unresolved.size()); i++) System.out.println("   " + unresolved.get(i));
        if (!unresolved.isEmpty()) System.exit(1);
    }

    private static boolean resolves(List<Path> resources, String value) {
        String path = value;
        if (!path.startsWith("/") && !path.toLowerCase().startsWith("textures/")) path = "/Textures/" + path;
        if (path.startsWith("/")) path = path.substring(1);
        for (Path resource : resources) {
            Path target = resource.resolve(path);
            if (value.endsWith(".rsi") ? Files.isRegularFile(target.resolve("meta.json")) : Files.exists(target)) return true;
        }
        return false;
    }
}
