package com.systemslab.flashsale.strategy;

public record DecrementResult(boolean success, int stockAfter) {

  public static DecrementResult soldOut(int stockAfter) {
    return new DecrementResult(false, stockAfter);
  }

  public static DecrementResult ok(int stockAfter) {
    return new DecrementResult(true, stockAfter);
  }
}
