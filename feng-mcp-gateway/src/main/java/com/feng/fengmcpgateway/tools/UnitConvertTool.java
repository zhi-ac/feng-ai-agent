package com.feng.fengmcpgateway.tools;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.util.Locale;
import java.util.Map;

/**
 * 单位换算：长度/重量/数据大小走"换算到基准单位再换出去"，温度单独处理（有偏移量）。
 */
public class UnitConvertTool {

    /** 单位 -> 换算到基准单位的系数。基准：长度 m、重量 kg、数据 byte */
    private static final Map<String, Double> LENGTH = Map.ofEntries(
            Map.entry("mm", 0.001), Map.entry("cm", 0.01), Map.entry("m", 1.0),
            Map.entry("km", 1000.0), Map.entry("inch", 0.0254), Map.entry("ft", 0.3048),
            Map.entry("mile", 1609.344));
    private static final Map<String, Double> WEIGHT = Map.of(
            "mg", 0.000001, "g", 0.001, "kg", 1.0, "t", 1000.0,
            "lb", 0.45359237, "oz", 0.028349523125);
    private static final Map<String, Double> DATA = Map.of(
            "b", 1.0, "kb", 1024.0, "mb", 1024.0 * 1024,
            "gb", 1024.0 * 1024 * 1024, "tb", 1024.0 * 1024 * 1024 * 1024);

    @Tool(description = "Convert a value between units of length (mm/cm/m/km/inch/ft/mile), "
            + "weight (mg/g/kg/t/lb/oz), data size (B/KB/MB/GB/TB) or temperature (c/f/k)")
    public String unitConvert(
            @ToolParam(description = "numeric value to convert") double value,
            @ToolParam(description = "source unit, e.g. km, kg, mb, c") String fromUnit,
            @ToolParam(description = "target unit, e.g. mile, lb, gb, f") String toUnit) {
        String from = fromUnit.trim().toLowerCase(Locale.ROOT);
        String to = toUnit.trim().toLowerCase(Locale.ROOT);

        Double result = convertTemperature(value, from, to);
        if (result == null) {
            result = convertByFactor(value, from, to, LENGTH);
        }
        if (result == null) {
            result = convertByFactor(value, from, to, WEIGHT);
        }
        if (result == null) {
            result = convertByFactor(value, from, to, DATA);
        }
        if (result == null) {
            throw new IllegalArgumentException("不支持的单位或跨类别换算: " + fromUnit + " -> " + toUnit
                    + "。支持长度/重量/数据大小/温度，且源目标必须同类");
        }
        return trim(value) + " " + fromUnit + " = " + trim(result) + " " + toUnit;
    }

    private static Double convertByFactor(double v, String from, String to, Map<String, Double> table) {
        Double f = table.get(from);
        Double t = table.get(to);
        if (f == null || t == null) {
            return null;
        }
        return v * f / t;
    }

    private static Double convertTemperature(double v, String from, String to) {
        Double celsius = switch (from) {
            case "c" -> v;
            case "f" -> (v - 32) * 5 / 9;
            case "k" -> v - 273.15;
            default -> null;
        };
        if (celsius == null) {
            return null;
        }
        return switch (to) {
            case "c" -> celsius;
            case "f" -> celsius * 9 / 5 + 32;
            case "k" -> celsius + 273.15;
            default -> null;
        };
    }

    private static String trim(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e15) {
            return String.valueOf((long) v);
        }
        return String.format(Locale.ROOT, "%.6g", v).replaceAll("0+$", "").replaceAll("\\.$", "");
    }
}