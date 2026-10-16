import java.lang.reflect.Method;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * What the id index makes of prototypes that declare themselves as variants.
 *
 * <p>{@code id: !type:CreateVariants} with {@code values: [A, B, C]} is expanded by the loader
 * ({@code PrototypeManager.Variantization}) into one prototype per item, and any value tagged the
 * same way inside it is replaced by its i-th item of {@code values} or {@code sequences}. The index
 * used to take the tag for the id: the variants were unknown, and every {@code parent:} or
 * {@code graph:} naming them was reported dead.
 *
 * <p>The variants are read here line by line, independently of the index's regex, and two things
 * are guarded with a non-zero exit: no key of the index may start with {@code !} (the junk id of the
 * old reading), and every id listed by a variants declaration has to come back out of the index.
 * Tagged values shorter than the list of ids are printed: the engine throws
 * {@code PrototypeLoadException} on them, so they are errors of the content, not of this reading.
 */
public final class MeasureVariants {
    private static final String TAG = "!type:CreateVariants";

    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        Path root = Paths.get(args[0]);

        Object ids = MeasureReferences.companion("RobustPrototypeIdIndex");
        Method prototypeIds = ids.getClass().getMethod("prototypeIds", CharSequence.class);

        int files = 0;
        int declarations = 0;
        int tagged = 0;
        List<String> expected = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        List<String> junk = new ArrayList<>();
        List<String> short_ = new ArrayList<>();

        long start = System.currentTimeMillis();
        for (Path file : MeasureHoles.prototypes(root)) {
            String text = MeasureHoles.read(file);
            if (text == null) continue;

            Map<String, String> found = (Map<String, String>) prototypeIds.invoke(ids, text);
            for (String id : found.keySet()) {
                if (id.startsWith("!")) junk.add(file + ": " + id);
            }
            if (!text.contains(TAG)) continue;
            files++;

            String[] lines = text.split("\r?\n", -1);
            int variants = 0;
            for (int i = 0; i < lines.length; i++) {
                String line = lines[i];
                String trimmed = line.strip();
                if (line.startsWith("- ")) variants = 0;
                if (trimmed.startsWith("#") || !trimmed.contains(TAG)) continue;

                // A new declaration resets the count: its tagged values answer to its own `id:`.
                boolean isId = trimmed.startsWith("id:") && indent(line) <= 2;
                List<String> items = items(lines, i, isId ? "values" : null);
                if (isId) {
                    declarations++;
                    variants = items.size();
                    for (String id : items) {
                        expected.add(id);
                        if (!found.containsKey(id)) missing.add(file + ": " + id);
                    }
                } else {
                    tagged++;
                    if (items.size() < variants) {
                        short_.add(file + ":" + (i + 1) + "  " + items.size() + " items for " + variants + " variants");
                    }
                }
            }
        }
        long took = System.currentTimeMillis() - start;

        System.out.println("files with variants: " + files);
        System.out.println("variant declarations: " + declarations + " | ids they list: " + expected.size());
        System.out.println("tagged values inside them: " + tagged);
        System.out.println("SHORTER THAN THE VARIANTS: " + short_.size());
        short_.forEach(s -> System.out.println("   " + s));
        System.out.println("MISSING: " + missing.size());
        missing.forEach(s -> System.out.println("   " + s));
        System.out.println("JUNK: " + junk.size());
        junk.forEach(s -> System.out.println("   " + s));
        System.out.println("full pass " + took + " ms");

        if (!missing.isEmpty() || !junk.isEmpty()) System.exit(1);
    }

    /**
     * The items of the list under the tag on line [at]: `values:` for an id, whichever of `values:`
     * or `sequences:` stands there for any other key. Only the next line deeper than the tag is read,
     * which is how every one of them is written in the content.
     */
    private static List<String> items(String[] lines, int at, String only) {
        List<String> result = new ArrayList<>();
        int base = indent(lines[at]);
        for (int j = at + 1; j < lines.length; j++) {
            String line = lines[j];
            if (line.isBlank()) continue;
            if (indent(line) <= base) break;
            String trimmed = line.strip();
            int colon = trimmed.indexOf(':');
            if (colon < 0) break;
            String key = trimmed.substring(0, colon).strip();
            if (only != null ? !key.equals(only) : !key.equals("values") && !key.equals("sequences")) continue;

            String rest = trimmed.substring(colon + 1).strip();
            if (rest.startsWith("[")) {
                result.addAll(flow(rest));
            } else {
                int keyIndent = indent(line);
                for (int k = j + 1; k < lines.length; k++) {
                    String item = lines[k];
                    if (item.isBlank()) continue;
                    if (indent(item) < keyIndent || !item.strip().startsWith("-")) break;
                    result.add(item.strip().substring(1).strip());
                }
            }
            break;
        }
        return result;
    }

    /** The top-level items of a flow sequence: `[ A, B ]` gives two, `[ [ ], [ X ] ]` too. */
    private static List<String> flow(String text) {
        List<String> result = new ArrayList<>();
        int depth = 0;
        StringBuilder current = new StringBuilder();
        for (char c : text.toCharArray()) {
            if (c == '#' && depth == 0) break;
            if (c == '[' && depth++ == 0) continue;
            if (c == ']' && --depth == 0) {
                if (!current.toString().isBlank()) result.add(current.toString().strip());
                break;
            }
            if (c == ',' && depth == 1) {
                result.add(current.toString().strip());
                current.setLength(0);
                continue;
            }
            current.append(c);
        }
        return result;
    }

    private static int indent(String line) {
        int i = 0;
        while (i < line.length() && (line.charAt(i) == ' ' || line.charAt(i) == '-')) {
            if (line.charAt(i) == '-' && (i + 1 >= line.length() || line.charAt(i + 1) != ' ')) break;
            i++;
        }
        return i;
    }
}
