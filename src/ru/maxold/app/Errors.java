package ru.maxold.app;

import android.util.Log;

final class Errors {

    private static final String TAG = "OldMax";

    private Errors() {
    }

    static String describe(Throwable error) {
        if (error == null) {
            return "Неизвестная ошибка";
        }

        StringBuilder result = new StringBuilder();

        Throwable current = error;
        int depth = 0;

        while (current != null && depth < 4) {

            if (depth > 0) {
                result.append(" -> ");
            }

            result.append(current.getClass().getSimpleName());

            StackTraceElement[] stack = current.getStackTrace();

            for (int i = 0; i < stack.length; i++) {
                StackTraceElement item = stack[i];

                if (item.getClassName().startsWith("ru.maxold.app")) {
                    result.append(" (");
                    result.append(item.getFileName());
                    result.append(":");
                    result.append(item.getLineNumber());
                    result.append(")");
                    break;
                }
            }

            current = current.getCause();
            depth++;
        }

        return result.toString();
    }

    static String report(String stage, Throwable error) {
        String message = stage + ": " + describe(error);
        Log.e(TAG, message);
        return message;
    }
}