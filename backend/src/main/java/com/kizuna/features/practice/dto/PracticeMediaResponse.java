package com.kizuna.features.practice.dto;

import org.springframework.core.io.Resource;

import java.net.URI;

/**
 * File nghe/ảnh để phát cho trình duyệt: có {@code redirect} thì tải thẳng từ kho đám mây,
 * không thì máy chủ trả {@code content} kèm {@code contentType}.
 */
public record PracticeMediaResponse(URI redirect, String contentType, Resource content) { }
