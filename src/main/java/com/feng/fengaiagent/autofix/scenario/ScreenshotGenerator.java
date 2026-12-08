package com.feng.fengaiagent.autofix.scenario;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * 验证截图生成器：把一次场景运行的结果画成 PNG 图片
 * <p>
 * 这是模拟截图（没有真机），显示输入、各项金额和校验结论，供人查看后判断 bug 是否修好。
 */
public final class ScreenshotGenerator {

    private static final int WIDTH = 760;
    private static final int HEIGHT = 510;

    private ScreenshotGenerator() {
    }

    /**
     * 生成截图
     *
     * @param outputFile 输出的 PNG 文件
     * @param ticketId  单号
     * @param result    场景运行结果数据
     * @return 截图文件路径
     */
    public static Path draw(Path outputFile, String ticketId, Map<String, Object> result) throws IOException {
        BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(new Color(245, 247, 250));
            g.fillRect(0, 0, WIDTH, HEIGHT);

            g.setColor(Color.WHITE);
            g.fillRoundRect(40, 30, WIDTH - 80, HEIGHT - 60, 18, 18);

            Font titleFont = font(Font.BOLD, 24);
            Font labelFont = font(Font.PLAIN, 17);
            Font valueFont = font(Font.BOLD, 18);
            g.setColor(new Color(28, 32, 38));
            g.setFont(titleFont);
            g.drawString("验证截图  " + ticketId, 70, 80);

            boolean passed = Boolean.TRUE.equals(result.get("passed"));
            String badge = passed ? "校验通过" : "校验失败";
            g.setFont(valueFont);
            int badgeWidth = 120;
            g.setColor(passed ? new Color(39, 150, 80) : new Color(205, 60, 60));
            g.fillRoundRect(WIDTH - 70 - badgeWidth, 54, badgeWidth, 36, 8, 8);
            g.setColor(Color.WHITE);
            g.drawString(badge, WIDTH - 70 - badgeWidth + 20, 80);

            String coupon = str(result.get("coupon"));
            String input = "单价 " + result.get("unitPrice") + " 元 × " + result.get("quantity") + " 件";
            if (!"NONE".equals(coupon)) {
                input += "，优惠券 " + coupon;
            }
            Object pay = result.get("pay");
            Object expected = result.get("expectedPay");
            boolean mismatch = pay != null && expected != null && !pay.equals(expected);

            int y = 135;
            y = row(g, labelFont, valueFont, y, "入口", "api".equals(result.get("entry")) ? "接口端" : "页面端", false);
            y = row(g, labelFont, valueFont, y, "输入", input, false);
            y = row(g, labelFont, valueFont, y, "订单总金额", result.get("total") + " 元", false);
            y = row(g, labelFont, valueFont, y, "优惠金额", result.get("discount") + " 元", false);
            y = row(g, labelFont, valueFont, y, "实付金额", pay + " 元", mismatch);
            y = row(g, labelFont, valueFont, y, "期望实付", expected + " 元", false);

            g.setFont(font(Font.PLAIN, 14));
            g.setColor(new Color(130, 136, 146));
            g.drawString("说明：本图由场景运行器根据运行结果自动生成，用于模拟验证截图。", 70, HEIGHT - 46);
        } finally {
            g.dispose();
        }
        Files.createDirectories(outputFile.getParent());
        ImageIO.write(image, "png", outputFile.toFile());
        return outputFile;
    }

    private static int row(Graphics2D g, Font labelFont, Font valueFont, int y, String label, String value,
                           boolean highlight) {
        g.setFont(labelFont);
        g.setColor(new Color(110, 116, 126));
        g.drawString(label, 70, y);
        g.setFont(valueFont);
        g.setColor(highlight ? new Color(205, 60, 60) : new Color(28, 32, 38));
        g.drawString(String.valueOf(value), 260, y);
        g.setColor(new Color(232, 235, 240));
        g.fillRect(70, y + 18, WIDTH - 140, 1);
        return y + 52;
    }

    private static Font font(int style, int size) {
        return new Font("Microsoft YaHei", style, size);
    }

    private static String str(Object value) {
        return value == null ? "" : value.toString();
    }
}
