/**
 * 订单计算结果
 */
public class OrderResult {

    /** 订单总金额 = 单价 × 数量 */
    private final int total;

    /** 优惠金额 */
    private final int discount;

    /** 实付金额 = 订单总金额 - 优惠金额 */
    private final int pay;

    public OrderResult(int total, int discount, int pay) {
        this.total = total;
        this.discount = discount;
        this.pay = pay;
    }

    public int getTotal() {
        return total;
    }

    public int getDiscount() {
        return discount;
    }

    public int getPay() {
        return pay;
    }
}
