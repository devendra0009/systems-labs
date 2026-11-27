package com.systemslab.flashsale.strategy;

/**
 * One implementation per spiral version. v1 = naive read-modify-write.
 */
public interface InventoryStrategy {

  String name();

  DecrementResult tryDecrement(String productId);
}
