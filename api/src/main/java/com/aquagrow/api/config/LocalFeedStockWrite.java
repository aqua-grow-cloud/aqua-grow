package com.aquagrow.api.config;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A write to the farm's own feed stock, orders or suppliers. A company that feeds from the warehouse no longer keeps
 * these, so {@link LocalFeedStockGuardConfig} refuses it before the request opens a session.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface LocalFeedStockWrite {
}
