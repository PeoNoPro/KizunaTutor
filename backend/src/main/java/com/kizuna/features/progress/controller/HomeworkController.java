package com.kizuna.features.progress.controller;

import com.kizuna.features.classroom.dto.ClassroomApiResponse;
import com.kizuna.features.classroom.exception.ClassroomExceptionHandler;
import com.kizuna.features.classroom.util.CurrentActor;
import com.kizuna.features.classroom.util.CurrentUserResolver;
import com.kizuna.features.progress.dto.HomeworkClassResponse;
import com.kizuna.features.progress.service.HomeworkOverviewService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Bài tập của mọi lớp đã mở trong một lần gọi (trang "Quản lý bài tập" của gia sư, "Bài tập của tôi" của học viên).
 * Header Authorization: Bearer &lt;token&gt;. Contract: specs/007-homework-assessment-progress/contracts/assignments.md.
 */
@RestController
@RequestMapping("/api/classrooms/homework")
@RequiredArgsConstructor
@CrossOrigin(origins = {"http://localhost:3000", "http://127.0.0.1:3000"})
public class HomeworkController extends ClassroomExceptionHandler {

    private final CurrentUserResolver currentUserResolver;
    private final HomeworkOverviewService service;

    @GetMapping
    public ClassroomApiResponse<List<HomeworkClassResponse>> list(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
        CurrentActor actor = currentUserResolver.resolve(auth);
        return ClassroomApiResponse.ok("Tải bài tập của các lớp thành công.", service.listAll(actor));
    }
}
