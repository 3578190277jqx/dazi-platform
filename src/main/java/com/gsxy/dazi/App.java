package com.gsxy.dazi;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 启动类（M0）。整个工程只有 8 个 Java 文件，一个模块一个文件。
 */
@SpringBootApplication
public class App {

    public static void main(String[] args) {
        SpringApplication.run(App.class, args);
    }

    /** 全局异常：业务异常带自己的 code，其余统一 500 */
    @RestControllerAdvice
    static class Errors {

        @ExceptionHandler(BizError.class)
        public R biz(BizError e) {
            return R.fail(e.getCode(), e.getMessage());
        }

        @ExceptionHandler(Exception.class)
        public R other(Exception e) {
            return R.fail(500, e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }
}
