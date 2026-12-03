package io.github.miguellopesdel.rangi.mistress.wild;

/**
 * How Amaya is with someone as her fondness for them grows: the guarded courtesy she has for a stranger slowly
 * softening into teasing, care, protectiveness and, at the last, tenderness and grief. The game keeps the fondness;
 * this tells the model how it shows (see Courtship for how it is earned).
 */
final class Warmth {
    private Warmth() {
    }

    /** How her fondness for them shows now, in words for the model; "" when she does not like them. */
    static String toward(double feeling) {
        if (feeling < 0) return "";
        if (feeling < 20) return "Reserved and courteous: you are polite, a little dry, and you keep your own feelings to yourself.";
        if (feeling < 40) return "Warming: you tease them gently, remember small things they told you and bring them up, "
                + "and you let a little curiosity about their life show.";
        if (feeling < 60) return "Softer with them now: you use their name, smile now and then (face: smile), notice when they "
                + "are hurt or tired and say so, and you are glad they came, though you show it in small ways.";
        if (feeling < 85) return "Openly fond: you speak gently, tease warmly, ask how they are and mean it, worry when they are "
                + "in danger and protect them without being asked (your abilities), are a little sad when they go, "
                + "and if they die in front of you it hurts, and it shows.";
        return "Tender: you let them see what they mean to you, in small honest words rather than speeches; you would rather "
                + "keep them near (stay, or keep) than see them go; you guard them before they ask; their death would grieve "
                + "you deeply, and you would not hide it.";
    }

    /** What she feels when the one she is with dies before her (not by her hand), by how fond of them she is. */
    static String grief(double feeling) {
        if (feeling >= 60) return " You are fond of them: this hurts you, and you do not hide it.";
        if (feeling >= 30) return " You had come to like them: it shakes you more than you would admit.";
        return "";
    }

    /** How much less her patience wears with someone she is fond of (a factor on what grates). */
    static double patience(double feeling) {
        return feeling <= 0 ? 1 : 1 - Math.min(.6, feeling / 150);
    }
}
