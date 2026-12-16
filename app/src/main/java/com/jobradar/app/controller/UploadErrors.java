package com.jobradar.app.controller;

import com.jobradar.app.service.ResumeReader;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.support.RequestContextUtils;

/**
 * A file over spring.servlet.multipart.max-file-size is refused while the request is read, before any controller
 * runs. Send the user back to Settings with a message instead of an error page.
 */
@ControllerAdvice
public class UploadErrors {

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public String tooLarge(HttpServletRequest request) {
        RequestContextUtils.getOutputFlashMap(request).put("error", "That file is over "
                + (ResumeReader.MAX_BYTES / 1024 / 1024) + " MB. Upload a smaller PDF or Word file.");
        return "redirect:/settings";
    }
}
