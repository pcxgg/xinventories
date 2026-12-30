package sh.pcx.mortar.shared;

import java.util.Map;
import java.util.function.Function;

/** What the stand-in answers, under the class name other PCX plugins look for. */
public final class Broker implements Function<String, Object> {

    private final Map<String, Object> answers;

    /** @param answers "meta" and each "operation/verb" to its answer or handle */
    public Broker(Map<String, Object> answers) {
        this.answers = answers;
    }

    @Override
    public Object apply(String name) {
        return name == null ? null : answers.get(name);
    }
}
