package io.github.miguellopesdel.rangi.mistress;

/**
 * What she holds against one who wronged her owner (or her): when they first and last did (ticks), how many blows
 * and how much, whether one of them came while her owner was low, and whether her owner struck them first.
 */
final class Grudge {
    int first, last, blows;
    float dealt;
    boolean whileLow, provoked;

    /**
     * Whether it is a deadly one. A creature that wronged her owner is an enemy. A player is only if they meant it:
     * struck three times or more, or hard (four hearts), or while her owner was low; and never if her owner began it.
     * One who struck her owner once in play, or only struck back, is taught a lesson, not killed.
     */
    boolean enemy(boolean player) {
        if (!player) return true;
        return !provoked && (blows >= 3 || dealt >= 8 || whileLow);
    }
}
