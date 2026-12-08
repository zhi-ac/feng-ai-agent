import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 场景运行入口（校验程序，不允许修改）
 * <p>
 * 用法：java Main unitPrice=60 quantity=2 coupon=FULL_100_MINUS_20 entry=web
 * <p>
 * 它先按业务规则独立算出期望的实付金额，再调用订单服务，把两者做比较。
 * 标准输出的最后一行是 RESULT 开头的结果数据；进程退出码 0 表示校验通过，1 表示校验失败。
 */
public class Main {

    public static void main(String[] args) {
        Map<String, String> params = parseArgs(args);
        String entry = params.getOrDefault("entry", "web");
        int unitPrice = Integer.parseInt(params.get("unitPrice"));
        int quantity = Integer.parseInt(params.get("quantity"));
        String coupon = params.getOrDefault("coupon", "NONE");

        int expectedPay = expectedPay(unitPrice, quantity, coupon);
        ScenarioLogger.info(entry, "按业务规则计算期望实付金额：" + expectedPay);

        OrderService orderService = new OrderService();
        OrderResult result = "api".equals(entry)
                ? orderService.submitOrderFromApi(unitPrice, quantity, coupon)
                : orderService.submitOrderFromPage(unitPrice, quantity, coupon);

        boolean passed = result.getPay() == expectedPay;
        if (passed) {
            ScenarioLogger.info(entry, "校验通过：实付 " + result.getPay() + "，与期望一致");
        } else {
            ScenarioLogger.error(entry, "校验失败：期望实付 " + expectedPay + "，实际实付 " + result.getPay());
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("entry", entry);
        data.put("unitPrice", unitPrice);
        data.put("quantity", quantity);
        data.put("coupon", coupon);
        data.put("total", result.getTotal());
        data.put("discount", result.getDiscount());
        data.put("pay", result.getPay());
        data.put("expectedPay", expectedPay);
        data.put("passed", passed);
        System.out.println("RESULT " + toJson(data));
        System.exit(passed ? 0 : 1);
    }

    /**
     * 按业务规则独立计算期望实付金额（与订单服务的实现无关）
     * 规则：一笔订单只能使用一张优惠券；订单总金额达到门槛时，按优惠券面值减免一次。
     */
    static int expectedPay(int unitPrice, int quantity, String coupon) {
        int total = unitPrice * quantity;
        int discount = 0;
        if ("FULL_100_MINUS_20".equals(coupon) && total >= 100) {
            discount = 20;
        } else if ("FULL_200_MINUS_50".equals(coupon) && total >= 200) {
            discount = 50;
        }
        return total - discount;
    }

    private static Map<String, String> parseArgs(String[] args) {
        Map<String, String> params = new HashMap<>();
        for (String arg : args) {
            int index = arg.indexOf('=');
            if (index > 0) {
                params.put(arg.substring(0, index), arg.substring(index + 1));
            }
        }
        return params;
    }

    private static String toJson(Map<String, Object> data) {
        StringBuilder json = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, Object> entry : data.entrySet()) {
            if (!first) {
                json.append(", ");
            }
            first = false;
            json.append('"').append(entry.getKey()).append("\": ");
            Object value = entry.getValue();
            if (value instanceof String) {
                json.append('"').append(value).append('"');
            } else {
                json.append(value);
            }
        }
        return json.append("}").toString();
    }
}
