import java.lang.reflect.Method;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Guards the candidates of a sprite-state rename: every {@code state: X} of the prototypes, in any
 * position of its line, has to make its file carry the key {@code state:X} in the shipped
 * {@code RobustYamlValueIndex.values}. A file missing from the candidates is never opened, and the
 * rename leaves its values pointing at a frame that no longer exists — without a word, because a
 * value the walk never saw cannot be listed as a conflict either. That is how 1126 values written
 * inside flow mappings ({@code icon: { sprite: …, state: icon }}) were missed.
 *
 * <p>The guard is <b>NOT KEYED</b>, and it fails the run.
 */
public final class MeasureStateKeys {
    private static final Pattern STATE = Pattern.compile("(?:^|[\\s{,\\-])state[ \\t]*:[ \\t]*[\"']?([A-Za-z0-9_][\\w.\\-]*)");

    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        Path root = Paths.get(args[0]);
        Object index = MeasureReferences.companion("RobustYamlValueIndex");
        Method values = index.getClass().getMethod("values", CharSequence.class);
        Method stateKey = index.getClass().getMethod("stateKey", String.class);

        long started = System.currentTimeMillis();
        int total = 0, flow = 0;
        List<String> missing = new ArrayList<>();
        for (Path file : MeasureHoles.prototypes(root)) {
            String text = MeasureHoles.read(file);
            if (text == null) continue;
            Map<String, Object> keys = (Map<String, Object>) values.invoke(index, text);
            String[] lines = text.split("\n", -1);
            for (int line = 0; line < lines.length; line++) {
                String code = lines[line];
                int comment = code.indexOf(" #");
                if (comment >= 0) code = code.substring(0, comment);
                if (code.stripLeading().startsWith("#")) continue;
                Matcher matcher = STATE.matcher(code);
                while (matcher.find()) {
                    total++;
                    if (code.contains("{")) flow++;
                    String value = matcher.group(1);
                    if (!keys.containsKey((String) stateKey.invoke(index, value))) {
                        missing.add(value + " in " + root.relativize(file) + ":" + (line + 1));
                    }
                }
            }
        }
        System.out.println("state values: " + total + " (on a line with a flow mapping: " + flow + ")");
        System.out.println("elapsed: " + (System.currentTimeMillis() - started) + " ms");
        System.out.println("NOT KEYED: " + missing.size());
        for (int i = 0; i < Math.min(20, missing.size()); i++) System.out.println("   " + missing.get(i));
        if (!missing.isEmpty()) System.exit(1);
    }
}
