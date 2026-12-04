package com.ultikits.plugins.backup.service;

import com.ultikits.plugins.backup.entity.BackupMetadata;
import com.ultikits.ultitools.interfaces.DataOperator;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

public final class StorageFault implements AutoCloseable {
    private final BackupService service;
    private final Field field;
    private final DataOperator<BackupMetadata> actual;

    @FunctionalInterface
    public interface Operation {
        Object invoke(DataOperator<BackupMetadata> actual, Method method, Object[] arguments) throws Throwable;
    }

    @SuppressWarnings("unchecked")
    public StorageFault(BackupService service, Operation fault) throws ReflectiveOperationException {
        this.service = service;
        field = BackupService.class.getDeclaredField("dataOperator");
        field.setAccessible(true);
        actual = (DataOperator<BackupMetadata>) field.get(service);
        field.set(service, Proxy.newProxyInstance(DataOperator.class.getClassLoader(),
            new Class<?>[]{DataOperator.class}, (proxy, method, arguments) -> fault.invoke(actual, method, arguments)));
    }

    public static Object run(DataOperator<BackupMetadata> actual, Method method, Object[] arguments) throws Throwable {
        try {
            return method.invoke(actual, arguments);
        } catch (InvocationTargetException failure) {
            throw failure.getCause();
        }
    }

    @Override
    public void close() throws IllegalAccessException {
        field.set(service, actual);
    }
}
