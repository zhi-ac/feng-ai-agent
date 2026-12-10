package com.feng.fengaiagent.techtrend.source;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;

/**
 * 订阅源（RSS 2.0）解析：用 JDK 自带的 XML 解析器，不引入新依赖
 */
final class RssParser {

    private RssParser() {
    }

    /**
     * 解析订阅源，返回全部 item 节点，顺序与订阅源一致
     *
     * @param feedName 源名称，只用于报错信息
     * @throws IOException 订阅源不是合法 XML
     */
    static List<Element> items(String xml, String feedName) throws IOException {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        try {
            // 订阅源是不可信的外部输入，禁止文档类型声明和外部实体
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            DocumentBuilder builder = factory.newDocumentBuilder();
            Document document = builder.parse(new InputSource(new StringReader(xml)));
            NodeList nodes = document.getElementsByTagName("item");
            List<Element> items = new ArrayList<>();
            for (int i = 0; i < nodes.getLength(); i++) {
                items.add((Element) nodes.item(i));
            }
            return items;
        } catch (ParserConfigurationException | SAXException e) {
            throw new IOException("订阅源解析失败：" + feedName, e);
        }
    }

    /**
     * 取 item 下指定子节点的文字，节点不存在时返回 null
     */
    static String childText(Element item, String tagName) {
        NodeList nodes = item.getElementsByTagName(tagName);
        if (nodes.getLength() == 0) {
            return null;
        }
        return nodes.item(0).getTextContent();
    }
}
