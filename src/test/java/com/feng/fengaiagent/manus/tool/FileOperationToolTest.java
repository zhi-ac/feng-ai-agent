package com.feng.fengaiagent.manus.tool;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileOperationToolTest {

    @TempDir
    Path tempDir;

    @Test
    void writeFile() {
        FileOperationTool fileOperationTool = new FileOperationTool(tempDir.toString());
        String fileName = "风风儿.txt";
        String content = "https://www.baidu.com 程序员编程学习交流";
        String result = fileOperationTool.writeFile(fileName, content, null);
        assertTrue(result.startsWith("File written successfully to: "));
        assertTrue(Files.exists(tempDir.resolve("file").resolve(fileName)));
    }

    @Test
    void readFile() {
        FileOperationTool fileOperationTool = new FileOperationTool(tempDir.toString());
        String fileName = "风风儿.txt";
        String content = "https://www.baidu.com 程序员编程学习交流";
        fileOperationTool.writeFile(fileName, content, null);
        // 写入的内容能原样读回来
        assertEquals(content, fileOperationTool.readFile(fileName, null));
        // 读取不存在的文件：返回出错说明，不抛异常
        assertTrue(fileOperationTool.readFile("不存在的文件.txt", null).startsWith("Error reading file"));
    }
}
