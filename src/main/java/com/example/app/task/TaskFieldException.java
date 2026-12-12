package com.example.app.task;

/**
 * 字段级校验失败。{@code field} 是对外字段名（title/tags/priority/dueDate/body），
 * {@code message} 是可直接展示给用户的中文文案，由 {@link TaskApiAdvice} 映射为 400。
 */
public class TaskFieldException extends RuntimeException {

    private final String field;

    public TaskFieldException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String field() {
        return field;
    }

    public String message() {
        return getMessage();
    }
}
