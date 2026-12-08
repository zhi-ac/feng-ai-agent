import java.util.HashMap;
import java.util.Map;

/**
 * 订单服务：计算订单实付金额
 * <p>
 * 页面端和接口端各有一个下单入口，最终都走同一套金额计算逻辑。
 */
public class OrderService {

    /** 优惠券定义：编码 -> [使用门槛, 优惠金额] */
    private static final Map<String, int[]> COUPONS = new HashMap<>();

    static {
        COUPONS.put("FULL_100_MINUS_20", new int[]{100, 20});
        COUPONS.put("FULL_200_MINUS_50", new int[]{200, 50});
    }

    /**
     * 页面端下单入口
     */
    public OrderResult submitOrderFromPage(int unitPrice, int quantity, String couponCode) {
        ScenarioLogger.info("web", "页面端提交订单：商品单价=" + unitPrice + "，数量=" + quantity
                + "，优惠券=" + couponCode);
        return placeOrder("web", unitPrice, quantity, couponCode);
    }

    /**
     * 接口端下单入口
     */
    public OrderResult submitOrderFromApi(int unitPrice, int quantity, String couponCode) {
        ScenarioLogger.info("api", "接口端调用下单接口：商品单价=" + unitPrice + "，数量=" + quantity
                + "，优惠券=" + couponCode);
        return placeOrder("api", unitPrice, quantity, couponCode);
    }

    /**
     * 下单：计算订单总金额、优惠金额和实付金额
     */
    private OrderResult placeOrder(String entry, int unitPrice, int quantity, String couponCode) {
        int total = unitPrice * quantity;
        ScenarioLogger.info(entry, "订单总金额：" + unitPrice + " × " + quantity + " = " + total);
        int discount = calculateDiscount(entry, total, quantity, couponCode);
        int pay = total - discount;
        ScenarioLogger.info(entry, "实付金额：" + total + " - " + discount + " = " + pay);
        return new OrderResult(total, discount, pay);
    }

    /**
     * 计算优惠金额：订单总金额达到优惠券的使用门槛时，按优惠券面值减免一张
     */
    private int calculateDiscount(String entry, int total, int quantity, String couponCode) {
        if (couponCode == null || couponCode.equals("NONE")) {
            ScenarioLogger.info(entry, "未使用优惠券，优惠金额：0");
            return 0;
        }
        int[] coupon = COUPONS.get(couponCode);
        if (coupon == null) {
            throw new IllegalArgumentException("未知优惠券：" + couponCode);
        }
        if (total < coupon[0]) {
            ScenarioLogger.info(entry, "优惠券校验：订单金额 " + total + " 未达到门槛 " + coupon[0]
                    + "，优惠券不可用，优惠金额：0");
            return 0;
        }
        ScenarioLogger.info(entry, "优惠券校验：订单金额 " + total + " 达到门槛 " + coupon[0] + "，优惠券可用");
        int discount = coupon[1] * quantity;
        ScenarioLogger.info(entry, "优惠金额：" + discount);
        return discount;
    }
}
