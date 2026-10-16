import java.lang.reflect.Method;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function1;

/**
 * Guards what {@code enum.Type.Member} completion and validation are built on. The enums come from
 * the shipped {@code RobustEnumIndex.enums} over every {@code .cs} of the checkout, and each
 * reference is judged by the shipped {@code RobustValidation.enumReference} — the rule the annotator
 * runs, fed with the same enums the index would give it.
 *
 * <p>The guard is <b>UNKNOWN TYPE</b>: a reference whose enum the index does not know at all. The
 * engine loads these enums from the same sources, so a miss means the declaration regex lost one
 * (an attribute, an underlying type, a comment in the body), and completion would offer nothing on
 * a reference that works in the game. A known type with a member it lacks is a fault of the content
 * and is printed as <b>UNKNOWN MEMBER</b>: `Enum.Parse` throws there when the prototype loads.
 */
public final class MeasureEnums {
    private static final Pattern REFERENCE = Pattern.compile("enum\\.[A-Za-z_][\\w.+]*");

    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        Path root = Paths.get(args[0]);

        Object index = MeasureReferences.companion("RobustEnumIndex");
        Method enums = index.getClass().getMethod("enums", CharSequence.class);
        Class<?> validation = MeasureReferences.pluginClass("RobustValidation");
        Object validator = validation.getField("INSTANCE").get(null);
        Method check = validation.getMethod("enumReference", String.class, Function1.class, Function0.class);
        Method problemStart = MeasureReferences.pluginClass("RobustValidation$EnumReferenceProblem").getMethod("getStart");
        Class<?> lookup = MeasureReferences.pluginClass("RobustEnums");
        Object instance = lookup.getField("INSTANCE").get(null);
        Method parse = lookup.getMethod("parse", String.class);
        Method shortName = lookup.getMethod("shortName", String.class);
        Class<?> referenceClass = MeasureReferences.pluginClass("RobustEnums$Reference");
        Method typeOf = referenceClass.getMethod("getType");
        Method memberOf = referenceClass.getMethod("getMember");

        long started = System.currentTimeMillis();
        Map<String, Set<String>> declared = new HashMap<>();
        int files = 0;
        for (Path file : MeasureHoles.sources(root, ".cs")) {
            String text = MeasureHoles.read(file);
            if (text == null) continue;
            files++;
            for (Map.Entry<String, Set<String>> entry :
                ((Map<String, Set<String>>) enums.invoke(index, text)).entrySet()) {
                declared.computeIfAbsent(entry.getKey(), k -> new LinkedHashSet<>()).addAll(entry.getValue());
            }
        }
        long indexed = System.currentTimeMillis() - started;

        Function1<String, Set<String>> byName = type -> {
            try {
                Set<String> members = declared.get((String) shortName.invoke(instance, type));
                return members == null ? Set.of() : members;
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        };
        Function0<java.util.Collection<String>> allNames = declared::keySet;

        int total = 0;
        Set<String> distinct = new LinkedHashSet<>();
        List<String> unknownType = new ArrayList<>();
        List<String> unknownMember = new ArrayList<>();
        for (Path file : MeasureHoles.prototypes(root)) {
            String text = MeasureHoles.read(file);
            if (text == null) continue;
            String[] lines = text.split("\n", -1);
            for (int line = 0; line < lines.length; line++) {
                String code = lines[line];
                int comment = code.indexOf(" #");
                if (comment >= 0) code = code.substring(0, comment);
                if (code.stripLeading().startsWith("#")) continue;
                Matcher matcher = REFERENCE.matcher(code);
                while (matcher.find()) {
                    String written = matcher.group();
                    Object reference = parse.invoke(instance, written);
                    if (reference == null) continue;
                    String member = (String) memberOf.invoke(reference);
                    if (member == null) continue;
                    total++;
                    distinct.add(written);
                    Object problem = check.invoke(validator, written, byName, allNames);
                    if (problem == null) continue;
                    String where = root.relativize(file) + ":" + (line + 1);
                    // The type is reported from right after `enum.`, a member from after the last dot.
                    if ((Integer) problemStart.invoke(problem) == 5) unknownType.add(written + " in " + where);
                    else unknownMember.add(written + " in " + where);
                }
            }
        }

        System.out.println(".cs files: " + files + ", enums: " + declared.size() + " (indexed in " + indexed + " ms)");
        System.out.println("references: " + total + ", distinct: " + distinct.size());
        System.out.println("elapsed: " + (System.currentTimeMillis() - started) + " ms");
        System.out.println("UNKNOWN MEMBER: " + unknownMember.size());
        for (String line : unknownMember) System.out.println("   " + line);
        System.out.println("UNKNOWN TYPE: " + unknownType.size());
        for (String line : unknownType) System.out.println("   " + line);
        if (!unknownType.isEmpty()) System.exit(1);
    }
}
