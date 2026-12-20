package com.feng.fengaiagent.manus.tool;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbacks;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;

/**
 * 工具回调的统一出口：在 Spring AI 生成的回调外包一层，把 inputSchema 里的
 * ToolContext 参数剔掉（模型不该看到、更不该填这个参数）。
 * <p>
 * 背景（spring-ai 1.0.0-M6 的缺陷，字节码已核实）：
 * 1）MethodToolCallback 执行时，只要 ToolContext 非空而方法签名没声明 ToolContext 参数，
 *    直接抛 "ToolContext is not supported by the method as an argument"——所以所有工具方法
 *    都要声明 ToolContext 参数（用不到的也声明，框架按类型注入，不走模型参数）。
 * 2）但 JsonSchemaGenerator.generateForMethodInput 会把 ToolContext 参数当普通参数写进
 *    inputSchema 且标成 required，模型会被诱导去填一个它根本拿不到的 userId。
 * 这里在注册出口统一清理 schema：删掉 toolContext 属性及其 required 项，执行仍委托原回调。
 */
public final class ManusToolCallbacks {

    /** schema 里要剔除的参数名：与工具方法里 ToolContext 形参的命名约定一致 */
    private static final String CONTEXT_PARAM = "toolContext";

    private ManusToolCallbacks() {
    }

    /**
     * 等价于 ToolCallbacks.from(...)，但返回的回调 schema 不含 ToolContext 参数
     */
    public static ToolCallback[] from(Object... toolObjects) {
        ToolCallback[] raw = ToolCallbacks.from(toolObjects);
        ToolCallback[] cleaned = new ToolCallback[raw.length];
        for (int i = 0; i < raw.length; i++) {
            cleaned[i] = new ContextFreeSchemaCallback(raw[i]);
        }
        return cleaned;
    }

    /**
     * 把 inputSchema 里的 toolContext 属性与 required 项删掉；其余原样保留
     */
    static String stripContextParam(String inputSchema) {
        if (inputSchema == null || !inputSchema.contains(CONTEXT_PARAM)) {
            return inputSchema;
        }
        JSONObject schema = JSONUtil.parseObj(inputSchema);
        JSONObject properties = schema.getJSONObject("properties");
        if (properties != null) {
            properties.remove(CONTEXT_PARAM);
        }
        JSONArray required = schema.getJSONArray("required");
        if (required != null) {
            required.remove(CONTEXT_PARAM);
        }
        return schema.toStringPretty();
    }

    /**
     * 委托原回调执行，只替换定义里的 inputSchema
     */
    private static final class ContextFreeSchemaCallback implements ToolCallback {

        private final ToolCallback delegate;
        private final ToolDefinition definition;

        private ContextFreeSchemaCallback(ToolCallback delegate) {
            this.delegate = delegate;
            ToolDefinition original = delegate.getToolDefinition();
            this.definition = ToolDefinition.builder()
                    .name(original.name())
                    .description(original.description())
                    .inputSchema(stripContextParam(original.inputSchema()))
                    .build();
        }

        @Override
        public ToolDefinition getToolDefinition() {
            return definition;
        }

        @Override
        public ToolMetadata getToolMetadata() {
            return delegate.getToolMetadata();
        }

        @Override
        public String call(String toolInput) {
            return delegate.call(toolInput);
        }

        @Override
        public String call(String toolInput, ToolContext toolContext) {
            return delegate.call(toolInput, toolContext);
        }
    }
}
