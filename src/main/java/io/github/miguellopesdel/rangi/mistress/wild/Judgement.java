package io.github.miguellopesdel.rangi.mistress.wild;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.Locale;

/**
 * What the language model makes of the player's last words, and what Amaya says back. The model only names a kind
 * from a closed list and how strongly (1 to 3); what that is worth is decided by {@link Courtship}.
 */
public record Judgement(String say, Kind kind, int intensity, Gesture gesture, boolean leave, Action action,
                        Face face, Move move, String pointAt, String leadTo, boolean stay, String promise,
                        boolean promiseKept, String ability, String abilityTarget) {
    public Judgement(String say, Kind kind, int intensity, Gesture gesture, boolean leave) {
        this(say, kind, intensity, gesture, leave, Action.NONE);
    }

    public Judgement(String say, Kind kind, int intensity, Gesture gesture, boolean leave, Action action) {
        this(say, kind, intensity, gesture, leave, action, Face.NONE, Move.NONE, "", "", false, "", false, "", "");
    }

    /** Her face as she says it (held a few seconds). */
    public enum Face { NONE, SMILE, SMIRK, STERN, OPEN;

        static Face of(String name) {
            try {
                return valueOf(name.strip().toUpperCase(Locale.ROOT));
            } catch (RuntimeException e) {
                return NONE;
            }
        }
    }

    /** Where she goes, in her vale (see Conduct). */
    public enum Move { NONE, APPROACH, STEP_BACK, CIRCLE, FOLLOW, LEAD, SIT_BESIDE, TURN_AWAY, STOP;

        static Move of(String name) {
            try {
                return valueOf(name.strip().toUpperCase(Locale.ROOT).replace(' ', '_'));
            } catch (RuntimeException e) {
                return NONE;
            }
        }
    }

    /** What she does, when the game lets her choose (only facing someone she drove out who came back). */
    public enum Action { NONE, KILL, EXPEL;

        static Action of(String name) {
            try {
                return valueOf(name.strip().toUpperCase(Locale.ROOT));
            } catch (RuntimeException e) {
                return NONE;
            }
        }
    }

    /** A kind of thing to say to her, with what one step of it does to fondness, respect and irritation. */
    public enum Kind {
        SINCERE(1.5, 1, 0), KINDNESS(2, .5, 0), HUMOR(1, 0, 0), CURIOSITY(1, 1, 0), COURAGE(.5, 2, 0),
        GIFT(2, .5, 0), FLATTERY(-1, -1, 3), DEMAND(-2, -2, 5), INSULT(-4, -1, 12), THREAT(-6, -2, 20),
        LIE(-3, -3, 6), DISRESPECT(-2, -2, 8), NEUTRAL(0, 0, 0);

        final double fondness, respect, irritation;

        Kind(double fondness, double respect, double irritation) {
            this.fondness = fondness;
            this.respect = respect;
            this.irritation = irritation;
        }

        static Kind of(String name) {
            try {
                return valueOf(name.strip().toUpperCase(Locale.ROOT));
            } catch (RuntimeException e) {
                return NEUTRAL;
            }
        }
    }

    public enum Gesture { NONE, BOW, SCORN, COVER, POINT, SIT, STAND, LOOK_AWAY;

        static Gesture of(String name) {
            try {
                return valueOf(name.strip().toUpperCase(Locale.ROOT));
            } catch (RuntimeException e) {
                return NONE;
            }
        }
    }

    /** The kinds as the prompt lists them, with what each means. */
    public static final String KINDS = """
            sincere: honest, personal, meant; kindness: considerate, gentle, generous; humor: genuinely witty or playful;
            curiosity: interest in you yourself (not your power); courage: brave, standing firm; gift: offering something;
            flattery: praise that is hollow, over the top, or used to win something from you (your power, your favour); \
            a genuine compliment, warm or playful, that fits the moment and the one saying it is sincere, kindness or humor; \
            weigh which it is from how it is said and what they have shown you before;
            demand: asking for, or angling for, your power or arms;
            insult: rude, mocking you; threat: threatening you or yours; lie: something you can tell is untrue;
            disrespect: orders, trying to rewrite who you are, ignoring you; neutral: none of these""";

    /**
     * Reads the model's answer. A clean JSON object is used as it is; anything else becomes her words with a neutral
     * judgement, so a model that forgets the format still speaks, it just moves nothing.
     */
    public static Judgement parse(String raw) {
        if (raw == null) return null;
        String text = raw.strip();
        if (text.startsWith("```")) text = text.replaceFirst("^```[a-zA-Z]*\\s*", "").replaceFirst("```\\s*$", "").strip();
        int start = text.indexOf('{'), end = text.lastIndexOf('}');
        if (start >= 0 && end > start) {
            try {
                JsonElement parsed = JsonParser.parseString(text.substring(start, end + 1));
                if (parsed.isJsonObject()) {
                    JsonObject o = parsed.getAsJsonObject();
                    String say = string(o, "say");
                    int intensity = 1;
                    try {
                        intensity = Math.max(1, Math.min(3, o.has("intensity") ? o.get("intensity").getAsInt() : 1));
                    } catch (RuntimeException ignored) {
                        // keep 1
                    }
                    boolean leave = o.has("leave") && o.get("leave").isJsonPrimitive() && o.get("leave").getAsBoolean();
                    boolean stay = o.has("stay") && o.get("stay").isJsonPrimitive() && o.get("stay").getAsBoolean();
                    boolean kept = o.has("promise_kept") && o.get("promise_kept").isJsonPrimitive() && o.get("promise_kept").getAsBoolean();
                    return new Judgement(say, Kind.of(string(o, "kind")), intensity, Gesture.of(string(o, "gesture").replace(' ', '_')), leave,
                            Action.of(string(o, "action")), Face.of(string(o, "face")), Move.of(string(o, "move")),
                            string(o, "point_at"), string(o, "lead_to"), stay, string(o, "promise"),
                            kept, string(o, "ability"), string(o, "ability_target"));
                }
            } catch (RuntimeException ignored) {
                // fall through to plain words
            }
        }
        return new Judgement(text, Kind.NEUTRAL, 1, Gesture.NONE, false);
    }

    private static String string(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }
}
