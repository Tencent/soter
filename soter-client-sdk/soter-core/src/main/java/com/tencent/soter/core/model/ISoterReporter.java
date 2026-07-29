package com.tencent.soter.core.model;

/**
 * Created by qingcuilu on 2024/2/18.
 */
public interface ISoterReporter {
    void reportError(int errCode, String errMsg);

    /**
     * Gets an experimental value. The supported value types are Boolean, Integer and String.
     * Primitive boolean and int values are boxed automatically when this method is called.
     *
     * @param key the experimental value key
     * @param defaultValue the value returned when the experimental value is unavailable
     * @param <T> the experimental value type
     * @return the experimental value, or defaultValue when it is unavailable
     */
    <T> T getExptValue(String key, T defaultValue);
}
