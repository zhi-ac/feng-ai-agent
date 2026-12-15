package com.feng.fengmcpgateway.guard;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * invoke_tool 的第二道闸：按工具的 inputSchema（JSON Schema 2020-12）校验 arguments。
 * schema 编译结果按字符串缓存——工具静态注册，schema 不会变，编译一次即可。
 */
public class SchemaValidator {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final JsonSchemaFactory FACTORY =
            JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);

    private final ConcurrentHashMap<String, JsonSchema> cache = new ConcurrentHashMap<>();

    /**
     * @return 校验错误列表；为空表示通过。arguments 不是合法 JSON 时返回单条错误。
     */
    public List<String> validate(String inputSchema, String argumentsJson) {
        JsonNode args;
        try {
            args = MAPPER.readTree(argumentsJson == null || argumentsJson.isBlank() ? "{}" : argumentsJson);
        } catch (Exception e) {
            return List.of("arguments 不是合法 JSON: " + e.getMessage());
        }
        if (!args.isObject()) {
            return List.of("arguments 必须是 JSON 对象，例如 {\"query\":\"cat\"}");
        }
        try {
            JsonSchema schema = cache.computeIfAbsent(inputSchema, FACTORY::getSchema);
            Set<ValidationMessage> messages = schema.validate(args);
            return messages.stream().map(ValidationMessage::getMessage).sorted().toList();
        } catch (Exception e) {
            // schema 本身有问题属于服务端缺陷，不拦截调用，交由工具自身兜底
            return List.of();
        }
    }
}