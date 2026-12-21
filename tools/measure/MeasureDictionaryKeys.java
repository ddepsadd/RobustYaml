import kotlin.jvm.functions.Function1;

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

/**
 * Guards the keys of dictionaries that are taken for prototype ids. Two sources decide it, both read
 * through the shipped code: the key type the index records per owning field ({@code dictKey:}), and,
 * where that type is {@code string}, {@code RobustDictionaryKeys.consensus} over the keys written.
 *
 * <p>Printed per field: how many mappings, how many keys became references, which kind, and the keys
 * the plugin will report as dead. The typed side matters on its own: a cast in the validator made
 * every key of a typed dictionary unchecked, and what this prints under {@code TYPED DEAD} is what
 * users start to see once that is fixed.
 *
 * <p>The guard is about blindness, not content: {@code weights:} of {@code weightedRandom} is the case
 * the rule exists for, and if not a single one of them is claimed the walk or the rule has gone
 * blind — the same failure {@code MeasureStates} guards against with its threshold.
 *
 * <p>Only block mappings directly under a declaration or a component are walked — the scope the
 * plugin answers too. Flow mappings ({@code cost: { Telecrystal: 4 }}) and tagged items are left out
 * by the parser, so the counts are a lower bound.
 */
public final class MeasureDictionaryKeys {
    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        Path root = Paths.get(args[0]);

        Class<?> indexClass = MeasureReferences.pluginClass("RobustDataFieldIndex");
        Object fields = MeasureReferences.companion("RobustDataFieldIndex");
        Method index = fields.getClass().getMethod("index", CharSequence.class);
        String classPrefix = (String) indexClass.getDeclaredField("CLASS_KEY").get(null);
        String componentPrefix = (String) indexClass.getDeclaredField("COMPONENT_KEY").get(null);
        String prototypePrefix = (String) indexClass.getDeclaredField("PROTOTYPE_KEY").get(null);
        String dictionaryPrefix = (String) indexClass.getDeclaredField("DICTIONARY_KEY_FIELD_KEY").get(null);
        String stringKeys = (String) indexClass.getDeclaredField("STRING_KEYS").get(null);

        Map<String, List<String>> classes = new HashMap<>();
        Map<String, String> components = new HashMap<>();
        Map<String, String> prototypeClasses = new HashMap<>();
        Map<String, String> kindsByClass = new HashMap<>();
        Map<String, String> dictionaries = new HashMap<>();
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
                } else if (key.startsWith(dictionaryPrefix)) {
                    dictionaries.putIfAbsent(key.substring(dictionaryPrefix.length()), entry.getValue());
                }
            }
        }
        long stringFields = dictionaries.values().stream().filter(stringKeys::equals).count();
        System.out.println("dictionary datafields: " + dictionaries.size() + " (string keys: " + stringFields
            + ", id keys: " + (dictionaries.size() - stringFields) + ")");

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

        Class<?> keysClass = MeasureReferences.pluginClass("RobustDictionaryKeys");
        Object keysObject = keysClass.getField("INSTANCE").get(null);
        Method consensus = keysClass.getMethod("consensus", List.class, Function1.class);
        Function1<String, Set<String>> lookup = id -> kindsOf.getOrDefault(id, Set.of());

        Map<String, int[]> claimed = new TreeMap<>();
        Map<String, Integer> unclaimed = new TreeMap<>();
        List<String> stringDead = new ArrayList<>();
        List<String> typedDead = new ArrayList<>();
        int typedKeys = 0;
        int typedDeadCount = 0;
        for (Path file : prototypes) {
            String text = MeasureHoles.read(file);
            if (text == null) continue;
            String relative = root.relativize(file).toString();
            for (Block declaration : Block.parse(text).children) {
                String kind = declaration.scalar("type");
                if (kind == null) continue;
                List<Block[]> owners = new ArrayList<>();
                String prototypeClass = prototypeClasses.get(kind);
                if (prototypeClass != null) owners.add(new Block[]{declaration});
                List<String> ownerClasses = new ArrayList<>();
                if (prototypeClass != null) ownerClasses.add(prototypeClass);
                Block componentList = declaration.child("components");
                if (componentList != null) {
                    for (Block component : componentList.children) {
                        String componentClass = components.get(component.scalar("type"));
                        if (componentClass == null) continue;
                        owners.add(new Block[]{component});
                        ownerClasses.add(componentClass);
                    }
                }

                for (int o = 0; o < owners.size(); o++) {
                    Block owner = owners.get(o)[0];
                    String ownerClass = ownerClasses.get(o);
                    for (Block field : owner.children) {
                        if (field.key == null || field.value != null || field.children.isEmpty()) continue;
                        List<String> keys = new ArrayList<>();
                        for (Block entry : field.children) if (entry.key != null) keys.add(entry.key);
                        if (keys.isEmpty()) continue;

                        String declaring = ownerOf(classes, ownerClass, field.key);
                        String side = declaring == null ? null : dictionaries.get(declaring + "." + field.key);
                        if (side == null) continue;
                        String label = declaring + "." + field.key;

                        if (!side.equals(stringKeys)) {
                            String keyKind = kindsByClass.get(side);
                            if (keyKind == null) continue;
                            for (String key : keys) {
                                typedKeys++;
                                if (kindsOf.getOrDefault(key, Set.of()).contains(keyKind)) continue;
                                typedDeadCount++;
                                if (typedDead.size() < 15) typedDead.add(label + " '" + key + "' (" + keyKind + ")   " + relative);
                            }
                            continue;
                        }

                        String agreed = (String) consensus.invoke(keysObject, keys, lookup);
                        if (agreed == null) {
                            unclaimed.merge(label, 1, Integer::sum);
                            continue;
                        }
                        int[] counts = claimed.computeIfAbsent(label + " -> " + agreed, k -> new int[2]);
                        counts[0]++;
                        counts[1] += keys.size();
                        for (String key : keys) {
                            if (!kindsOf.getOrDefault(key, Set.of()).isEmpty()) continue;
                            stringDead.add(label + " '" + key + "' (" + agreed + ")   " + relative);
                        }
                    }
                }
            }
        }

        System.out.println();
        System.out.println("string-keyed dictionaries claimed by their keys (mappings, keys):");
        int claimedKeys = 0;
        for (Map.Entry<String, int[]> entry : claimed.entrySet()) {
            claimedKeys += entry.getValue()[1];
            System.out.println("   " + entry.getKey() + ": " + entry.getValue()[0] + ", " + entry.getValue()[1]);
        }
        System.out.println("CLAIMED KEYS: " + claimedKeys);
        System.out.println("string-keyed mappings left as text: " + unclaimed.values().stream().mapToInt(i -> i).sum()
            + " " + unclaimed);
        System.out.println("STRING DEAD: " + stringDead.size());
        for (String dead : stringDead) System.out.println("   " + dead);

        System.out.println();
        System.out.println("keys of id-keyed dictionaries: " + typedKeys);
        System.out.println("TYPED DEAD: " + typedDeadCount);
        for (String dead : typedDead) System.out.println("   " + dead);

        boolean weightsClaimed = claimed.keySet().stream().anyMatch(k -> k.startsWith("WeightedRandomPrototype.weights"));
        if (!weightsClaimed) {
            System.out.println();
            System.out.println("No `weights:` of a weightedRandom was claimed: the walk or the rule has gone blind.");
            System.exit(1);
        }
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
