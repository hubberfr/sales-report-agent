package org.example.salesreportagent.dataset;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.Map;

@RestController
@RequestMapping("/api/sessions/{sessionId}")
@RequiredArgsConstructor
public class DatasetController {
    private final DatasetService datasets;

    @GetMapping("/datasets/current")
    public DatasetService.Current current(@PathVariable long sessionId) {
        return datasets.current(sessionId);
    }

    @PostMapping(value = "/datasets", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public DatasetService.Preview upload(@PathVariable long sessionId, @RequestParam MultipartFile file) {
        try (var input = file.getInputStream()) {
            return datasets.previewCsv(sessionId, file.getOriginalFilename(), input);
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "无法读取上传文件");
        }
    }

    @PostMapping("/datasets/{uploadId}/confirm")
    public long confirm(@PathVariable long sessionId, @PathVariable String uploadId,
                        @RequestBody(required = false) Map<String, String> mapping) {
        return datasets.confirm(sessionId, uploadId, mapping == null ? Map.of() : mapping).id();
    }
}
