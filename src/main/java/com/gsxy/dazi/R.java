package com.gsxy.dazi;

/**
 * 统一返回结构（M0）：code 为 0 表示成功，其余为业务错误码。
 * 与 BizError 放在同一个文件里，避免为两个小类各建一个文件。
 */
public class R {

    private int code;
    private String msg;
    private Object data;

    public R(int code, String msg, Object data) {
        this.code = code;
        this.msg = msg;
        this.data = data;
    }

    public static R ok(Object data) {
        return new R(0, "ok", data);
    }

    public static R fail(int code, String msg) {
        return new R(code, msg, null);
    }

    public int getCode() {
        return code;
    }

    public String getMsg() {
        return msg;
    }

    public Object getData() {
        return data;
    }
}

/** 业务异常：带状态码，交给全局异常处理器转成 R */
class BizError extends RuntimeException {

    private final int code;

    BizError(int code, String msg) {
        super(msg);
        this.code = code;
    }

    int getCode() {
        return code;
    }
}
