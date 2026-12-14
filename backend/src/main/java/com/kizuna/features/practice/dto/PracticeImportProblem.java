package com.kizuna.features.practice.dto;

/** Một lỗi trong tệp Excel đề. {@code row = 0} là lỗi ở sheet De hoặc lỗi chung của cả tệp. */
public record PracticeImportProblem(int row, String message) { }
