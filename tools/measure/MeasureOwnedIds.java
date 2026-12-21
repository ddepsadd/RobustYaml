import java.lang.reflect.Method;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Guards the values that become prototype references by the owner of their key rather than by its
 * name: names a datafield declares as an id somewhere and as something else elsewhere (`rules`,
 * `name`, `key`…), resolved through `ownerProtoField:<Owner>.<field>` of the shipped index. Rename
 * writes through that rule, so every value it claims is checked against the ids the content
 * declares under the owner's kind.
 *
 * <p>Printed per owning field: how many values, how many are ids of that kind, how many are dead (no
 * such id at all) and how many are ids of another kind only. The run fails when a field has more
 * values that are not ids of its kind than values that are — the shape of an owner resolved wrongly,
 * which would hand rename values it has no business touching.
 *
 * <p>Only block mappings directly under a declaration or a component are walked, as the plugin does;
 * `!type:` items are left out, so the counts are a lower bound.
 */
public final class MeasureOwnedIds {
    private static final Pattern ID = Pattern.compile("[A-Za-z][\\w.-]*");

    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        Path root = Paths.get(args[0]);

        Class<?> indexClass = MeasureReferences.pluginClass("RobustDataFieldIndex");
        Object fields = MeasureReferences.companion("RobustDataFieldIndex");
        Method index = fields.getClass().getMethod("index", CharSequence.class);
        String classPrefix = (String) indexClass.getDeclaredField("CLASS_KEY").get(null);
        String componentPrefix = (String) indexClass.getDeclaredField("COMPONENT_KEY").get(null);
        String prototypePrefix = (String) indexClass.getDeclaredField("PROTOTYPE_KEY").get(null);
        String protoFieldPrefix = (String) indexClass.getDeclaredField("PROTOTYPE_FIELD_KEY").get(null);
        String plainFieldPrefix = (String) indexClass.getDeclaredField("PLAIN_FIELD_KEY").get(null);
        String ownerPrefix = (String) indexClass.getDeclaredField("OWNER_PROTOTYPE_FIELD_KEY").get(null);

        Map<String, List<String>> classes = new HashMap<>();
        Map<String, String> components = new HashMap<>();
        Map<String, String> prototypeClasses = new HashMap<>();
        Map<String, String> kindsByClass = new HashMap<>();
        Map<String, String> owned = new HashMap<>();
        Set<String> protoNames = new HashSet<>();
        Set<String> plainNames = new HashSet<>();
        for (Path file : MeasureHoles.sources(root, ".cs")) {
            String text = MeasureHoles.read(file);
            if (text == null) continue;
            for (Map.Entry<String, String> entry : ((Map<String, String>) index.invoke(fields, text)).entrySet()) {
                String key = entry.getKey();
                if (key.startsWith(classPrefix)) {
                    classes.computeIfAbsent(key.substring(classPrefix.length()), k -> new ArrayList<>()).add(entry.getValue());
                } else if (key.startsWith(componentPrefix)) {
                    components.putIfAbsent(key.substring(componentPrefix.length()), entry.getValue());
                } else if (key.startsWith(prototypePrefix)) {
                    String kind = key.substring(prototypePrefix.length());
                    prototypeClasses.putIfAbsent(kind, entry.getValue());
                    kindsByClass.putIfAbsent(entry.getValue(), kind);
                } else if (key.startsWith(ownerPrefix)) {
                    owned.putIfAbsent(key.substring(ownerPrefix.length()), entry.getValue());
                } else if (key.startsWith(protoFieldPrefix)) {
                    protoNames.add(key.substring(protoFieldPrefix.length()));
                } else if (key.startsWith(plainFieldPrefix)) {
                    plainNames.add(key.substring(plainFieldPrefix.length()));
                }
            }
        }
        Set<String> ambiguous = new HashSet<>(protoNames);
        ambiguous.retainAll(plainNames);
        System.out.println("names declared an id somewhere: " + protoNames.size() + ", of them also otherwise: "
            + ambiguous.size() + "; owner-typed fields in the index: " + owned.size());

        Object ids = MeasureReferences.companion("RobustPrototypeIdIndex");
        Method prototypeIds = ids.getClass().getMethod("prototypeIds", CharSequence.class);
        List<Path> prototypes = MeasureHoles.prototypes(root);
        Map<String, Set<String>> kindsOf = new HashMap<>();
        for (Path file : prototypes) {
            String text = MeasureHoles.read(file);
            if (text == null) continue;
            for (Map.Entry<String, String> entry : ((Map<String, String>) prototypeIds.invoke(ids, text)).entrySet()) {
                Set<String> kinds = kindsOf.computeIfAbsent(entry.getKey(), k -> new HashSet<>());
                for (String site : entry.getValue().split(";")) {
                    int at = site.indexOf('@');
                    if (at > 0) kinds.add(site.substring(0, at));
                }
            }
        }

        // owner.field -> {values, ids of the kind, dead, other kind only}
        Map<String, int[]> perField = new TreeMap<>();
        List<String> samples = new ArrayList<>();
        for (Path file : prototypes) {
            String text = MeasureHoles.read(file);
            if (text == null) continue;
            String relative = root.relativize(file).toString();
            for (Block declaration : Block.parse(text).children) {
                String kind = declaration.scalar("type");
                if (kind == null) continue;
                List<Block> owners = new ArrayList<>();
                List<String> ownerClasses = new ArrayList<>();
                String prototypeClass = prototypeClasses.get(kind);
                if (prototypeClass != null) {
                    owners.add(declaration);
                    ownerClasses.add(prototypeClass);
                }
                Block componentList = declaration.child("components");
                if (componentList != null) {
                    for (Block component : componentList.children) {
                        String componentClass = components.get(component.scalar("type"));
                        if (componentClass == null) continue;
                        owners.add(component);
                        ownerClasses.add(componentClass);
                    }
                }

                for (int o = 0; o < owners.size(); o++) {
                    for (Block field : owners.get(o).children) {
                        if (field.key == null || !ambiguous.contains(field.key)) continue;
                        String declaring = ownerOf(classes, ownerClasses.get(o), field.key);
                        if (declaring == null) continue;
                        String idClass = owned.get(declaring + "." + field.key);
                        String fieldKind = idClass == null ? null : kindsByClass.get(idClass);
                        if (fieldKind == null) continue;

                        String label = declaring + "." + field.key + " -> " + fieldKind;
                        int[] counts = perField.computeIfAbsent(label, k -> new int[4]);
                        for (String value : valuesOf(field)) {
                            // `null` is the value a nullable id field is meant to take ("no flash", "not
                            // paintable"), and the engine never reads it as an id.
                            if (!ID.matcher(value).matches() || value.equals("null")) continue;
                            counts[0]++;
                            Set<String> declared = kindsOf.getOrDefault(value, Set.of());
                            if (declared.contains(fieldKind)) {
                                counts[1]++;
                            } else if (declared.isEmpty()) {
                                counts[2]++;
                                if (samples.size() < 15) samples.add("DEAD " + label + " '" + value + "'   " + relative);
                            } else {
                                counts[3]++;
                                if (samples.size() < 15) samples.add("OTHER KIND " + label + " '" + value + "' " + declared + "   " + relative);
                            }
                        }
                    }
                }
            }
        }

        int values = 0, good = 0, dead = 0, other = 0;
        List<String> wrong = new ArrayList<>();
        System.out.println();
        System.out.println("fields claimed by their owner (values, ids of the kind, dead, another kind only):");
        for (Map.Entry<String, int[]> entry : perField.entrySet()) {
            int[] c = entry.getValue();
            if (c[0] == 0) continue;
            values += c[0];
            good += c[1];
            dead += c[2];
            other += c[3];
            System.out.println("   " + entry.getKey() + ": " + c[0] + ", " + c[1] + ", " + c[2] + ", " + c[3]);
            if (c[2] + c[3] > c[1]) wrong.add(entry.getKey());
        }
        System.out.println("VALUES: " + values + "  IDS OF THE KIND: " + good + "  DEAD: " + dead + "  OTHER KIND: " + other);
        for (String sample : samples) System.out.println("   " + sample);
        System.out.println("FIELDS MOSTLY NOT IDS: " + wrong.size() + " " + wrong);
        if (!wrong.isEmpty()) System.exit(1);
    }

    /** The scalars a field holds: its own value, the items of a flow list, or the items of a block list. */
    private static List<String> valuesOf(Block field) {
        List<String> values = new ArrayList<>();
        if (field.value != null) {
            String value = field.value;
            int comment = value.indexOf(" #");
            if (comment >= 0) value = value.substring(0, comment).trim();
            if (value.startsWith("[") && value.endsWith("]")) {
                for (String part : value.substring(1, value.length() - 1).split(",")) {
                    String item = Block.unquote(part.trim());
                    if (!item.isEmpty()) values.add(item);
                }
            } else if (!value.startsWith("!") && !value.startsWith("{") && !value.startsWith("&") && !value.startsWith("*")) {
                values.add(Block.unquote(value));
            }
            return values;
        }
        for (Block item : field.children) {
            if (item.key != null) continue;
            if (item.value != null) {
                values.add(Block.unquote(item.value));
            } else if (item.children.size() == 1 && item.children.get(0).key == null && item.children.get(0).value != null) {
                String value = item.children.get(0).value;
                int comment = value.indexOf(" #");
                if (comment >= 0) value = value.substring(0, comment).trim();
                values.add(Block.unquote(value));
            }
        }
        return values;
    }

    /** The class among [start] and its bases that declares [field] — the walk `RobustDataFields.ownerOfField` takes. */
    private static String ownerOf(Map<String, List<String>> classes, String start, String field) {
        ArrayDeque<String> queue = new ArrayDeque<>(List.of(start));
        Set<String> visited = new HashSet<>();
        while (!queue.isEmpty()) {
            String current = queue.removeFirst();
            if (!visited.add(current) || visited.size() > 32) continue;
            for (String value : classes.getOrDefault(current, List.of())) {
                String[] parts = value.split("\\|", -1);
                if (parts.length > 1 && List.of(parts[1].split(",")).contains(field)) return current;
                if (parts.length > 0 && !parts[0].isEmpty()) queue.addAll(List.of(parts[0].split(",")));
            }
        }
        return null;
    }
}
