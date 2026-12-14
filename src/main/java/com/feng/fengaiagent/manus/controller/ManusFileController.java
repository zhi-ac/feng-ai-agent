package com.feng.fengaiagent.manus.controller;

import com.feng.fengaiagent.shared.AppPaths;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * AI 超级智能体产生的文件的下载接口。
 * 只允许下载临时目录（tmp）下的已有文件，防止通过路径下载到项目里的其他文件。
 */
@RestController
@RequestMapping("/ai/manus/files")
public class ManusFileController {

    private final AppPaths appPaths;

    public ManusFileController(AppPaths appPaths) {
        this.appPaths = appPaths;
    }

    @GetMapping("/download")
    public ResponseEntity<Resource> download(@RequestParam("path") String path) throws IOException {
        Path target = resolveInsideFileRoot(appPaths.tmpPath(), path);
        if (target == null) {
            return ResponseEntity.notFound().build();
        }
        String fileName = target.getFileName().toString();
        // 文件名可能含中文，按标准方式编码后放进响应头，浏览器才能正确还原文件名
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(fileName, StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(new FileSystemResource(target));
    }

    /**
     * 把相对路径换算成临时目录下的实际文件；不在临时目录内、或文件不存在时返回 null
     *
     * @param root 临时目录
     */
    static Path resolveInsideFileRoot(Path root, String relativePath) throws IOException {
        if (relativePath == null || relativePath.isBlank() || relativePath.startsWith("/") || relativePath.startsWith("\\")) {
            return null;
        }
        root = root.toAbsolutePath().normalize();
        // normalize 会消掉路径里的 ".."，之后再判断是否仍在临时目录内
        Path target = root.resolve(relativePath).toAbsolutePath().normalize();
        if (!target.startsWith(root) || !Files.isRegularFile(target)) {
            return null;
        }
        return target;
    }
}
