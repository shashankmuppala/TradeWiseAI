package com.tradewise.backtest;

/** Thrown when a simulation reads a bar that had not closed yet. */
public class LookAheadException extends RuntimeException {

    public LookAheadException(String message) {
        super(message);
    }
}
