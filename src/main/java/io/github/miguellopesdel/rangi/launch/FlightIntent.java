package io.github.miguellopesdel.rangi.launch;

/** Lets vanilla flight controls update the state protected during the current tick. */
public interface FlightIntent {
    void rangi$acceptFlightIntent();
}
