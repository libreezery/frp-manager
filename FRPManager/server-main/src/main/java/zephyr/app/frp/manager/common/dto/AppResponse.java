package zephyr.app.frp.manager.common.dto;

import lombok.Data;
import zephyr.app.frp.manager.common.enums.AppResponseCode;

/**
 * 统一响应体：所有接口（含异常分支）都返回该结构，前端 ApiUtils 按 code 判定成败。
 * data 使用泛型，避免前端拿到无类型的 Object。
 *
 * @author BREEZE
 */
@Data
public class AppResponse<T> {

    private AppResponseCode code;

    private String msg;

    private T data;

    /** 通用构造：指定响应码与数据 */
    public static <T> AppResponse<T> response(AppResponseCode code, String message, T data) {
        final AppResponse<T> appResponse = new AppResponse<>();
        appResponse.setCode(code);
        appResponse.setMsg(message);
        appResponse.setData(data);
        return appResponse;
    }

    /** 成功（自定义提示语） */
    public static <T> AppResponse<T> success(String message, T data) {
        return response(AppResponseCode.SUCCESS, message, data);
    }

    /** 成功（默认提示语「请求成功」） */
    public static <T> AppResponse<T> success(T data) {
        return response(AppResponseCode.SUCCESS, "请求成功", data);
    }

    /** 失败（默认 500 响应码） */
    public static <T> AppResponse<T> fail(String message, T data) {
        return response(AppResponseCode.FAIL, message, data);
    }

    /** 失败（无数据） */
    public static <T> AppResponse<T> fail(String message) {
        return response(AppResponseCode.FAIL, message, null);
    }
}
