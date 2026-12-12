package com.ultikits.plugins.backup.service;

import com.ultikits.plugins.backup.entity.BackupMetadata;
import com.ultikits.ultitools.interfaces.DataOperator;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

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

    /** A FIFO barrier lets tests inspect storage without racing a write or its retention pass. */
    public static void awaitWrites(BackupService service) throws Exception {
        writer(service).submit(() -> {}).get(10, TimeUnit.SECONDS);
    }

    static ExecutorService writer(BackupService service) throws ReflectiveOperationException {
        Field writer = BackupService.class.getDeclaredField("writer");
        writer.setAccessible(true);
        return (ExecutorService) writer.get(service);
    }

    @Override
    public void close() throws IllegalAccessException {
        field.set(service, actual);
    }
}
