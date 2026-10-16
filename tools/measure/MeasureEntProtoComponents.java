import java.lang.reflect.Method;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Guards the rule behind {@code EntProtoId<T>}: an id written into such a field names an entity that,
 * with its parents merged in, carries the component {@code T} — what
 * {@code EntProtoIdSerializer<T>.Validate} demands. The component name is derived from the class by
 * the shipped {@code RobustComponentNameIndex.protoName}, the same call the annotator makes.
 *
 * <p>The guards are <b>VIOLATIONS</b> and a floor of a hundred values checked. <b>VIOLATIONS</b>: the linter fails CI on each of them, so a checkout that passes
 * CI has none, and a non-zero count means the rule — or this model of inheritance — is wrong.
 * Fields outside components (on prototypes) are counted and left out: the walk below only knows
 * which component owns a key.
 */
public final class MeasureEntProtoComponents {
    private static final Pattern FIELD = Pattern.compile(
        "\\[[^\\]]*\\bDataField(?:Attribute)?(?:\\(\\s*\"(\\w+)\"[^\\]]*|\\([^\\]]*\\)|)[^\\]]*\\]" +
            "[^;{}]*?\\b(?:List<|HashSet<|IReadOnlyList<|IEnumerable<)?EntProtoId<(\\w+)>\\??>?(?:\\[\\])?\\??\\s+(\\w+)\\s*(?:[;={])");
    private static final Pattern CLASS = Pattern.compile("\\b(?:class|record|struct)\\s+(\\w+)");

    public static void main(String[] args) throws Exception {
        Path root = Paths.get(args[0]);
        Object names = MeasureReferences.companion("RobustComponentNameIndex");
        Method protoName = names.getClass().getMethod("protoName", String.class);

        // component → yaml key → required component
        Map<String, Map<String, String>> fields = new HashMap<>();
        int declared = 0, outsideComponents = 0;
        for (Path file : MeasureHoles.sources(root, ".cs")) {
            String text = MeasureHoles.read(file);
            if (text == null || !text.contains("EntProtoId<")) continue;
            Matcher m = FIELD.matcher(text);
            while (m.find()) {
                if (m.group(2).equals("T")) continue;
                declared++;
                String owner = null;
                Matcher c = CLASS.matcher(text.substring(0, m.start()));
                while (c.find()) owner = c.group(1);
                if (owner == null || !owner.endsWith("Component")) {
                    outsideComponents++;
                    continue;
                }
                String key = m.group(1) != null ? m.group(1) : decapitalize(m.group(3));
                String component = (String) protoName.invoke(names, owner);
                String required = (String) protoName.invoke(names, m.group(2));
                fields.computeIfAbsent(component, k -> new HashMap<>()).put(key, required);
            }
        }

        Map<String, List<Block>> entities = new HashMap<>();
        List<Block> all = new ArrayList<>();
        for (Path file : MeasureHoles.prototypes(root)) {
            String text = MeasureHoles.read(file);
            if (text == null) continue;
            for (Block item : Block.parse(text).children) {
                if (item.key != null || !"entity".equals(item.scalar("type"))) continue;
                all.add(item);
                String id = item.scalar("id");
                if (id != null) entities.computeIfAbsent(id, k -> new ArrayList<>()).add(item);
            }
        }

        Map<String, Set<String>> cache = new HashMap<>();
        int checked = 0;
        List<String> violations = new ArrayList<>();
        for (Block entity : all) {
            Block components = entity.child("components");
            if (components == null) continue;
            for (Block item : components.children) {
                if (item.key != null) continue;
                Map<String, String> keys = fields.get(item.scalar("type"));
                if (keys == null) continue;
                for (Block child : item.children) {
                    String required = child.key == null ? null : keys.get(child.key);
                    if (required == null) continue;
                    for (String id : values(child)) {
                        if (!entities.containsKey(id)) continue; // a dead id is another rule's finding
                        checked++;
                        if (!componentsOf(entities, id, cache, new HashSet<>()).contains(required)) {
                            violations.add(entity.scalar("id") + "/" + item.scalar("type") + "." + child.key + ": " + id + " lacks " + required);
                        }
                    }
                }
            }
        }

        System.out.println("EntProtoId<T> fields: " + declared + " (" + outsideComponents + " outside components, not walked)");
        System.out.println("values checked: " + checked);
        fields.forEach((component, keys) -> keys.forEach((key, required) ->
            System.out.println("   " + component + "." + key + " requires " + required)));
        System.out.println("VIOLATIONS: " + violations.size());
        for (int i = 0; i < Math.min(30, violations.size()); i++) System.out.println("   " + violations.get(i));
        // A blind walk finds no violations either: fewer than a hundred values means the field regex or
        // the component walk stopped seeing the content, not that the content got cleaner.
        if (!violations.isEmpty() || checked < 100) System.exit(1);
    }

    private static List<String> values(Block node) {
        List<String> found = new ArrayList<>();
        if (node.value != null) {
            String v = node.value.trim();
            if (v.startsWith("[") && v.endsWith("]")) {
                for (String piece : v.substring(1, v.length() - 1).split(",")) if (!piece.isBlank()) found.add(piece.trim().replace("\"", ""));
            } else if (!v.isEmpty()) found.add(v.replace("\"", ""));
        }
        for (Block item : node.children) {
            if (item.key == null && item.value != null) found.add(item.value.trim());
        }
        return found;
    }

    private static Set<String> componentsOf(Map<String, List<Block>> entities, String id, Map<String, Set<String>> cache, Set<String> visited) {
        Set<String> known = cache.get(id);
        if (known != null) return known;
        Set<String> found = new HashSet<>();
        if (!visited.add(id)) return found;
        for (Block entity : entities.getOrDefault(id, List.of())) {
            Block components = entity.child("components");
            if (components != null) {
                for (Block item : components.children) {
                    String type = item.key == null ? item.scalar("type") : null;
                    if (type != null) found.add(type);
                }
            }
            List<String> parents = new ArrayList<>();
            MeasureStates.collectParents(entity, parents);
            for (String parent : parents) found.addAll(componentsOf(entities, parent, cache, visited));
        }
        cache.put(id, found);
        return found;
    }

    private static String decapitalize(String name) {
        return name.isEmpty() ? name : Character.toLowerCase(name.charAt(0)) + name.substring(1);
    }
}
