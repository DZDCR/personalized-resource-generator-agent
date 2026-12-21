package com.example.learning.profile.controller;

import com.example.learning.common.ApiResult;
import com.example.learning.profile.service.ProfileService;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 画像接口。
 */
@RestController
@RequestMapping("/api/profile")
@RequiredArgsConstructor
public class ProfileController {

    private final ProfileService profileService;

    /** 返回最新版本画像（含 meta.version / meta.confidence / meta.difficulty_level）。 */
    @GetMapping("/{studentId}")
    public ApiResult<JsonNode> get(@PathVariable Long studentId) {
        return ApiResult.success(profileService.getProfile(studentId));
    }
}
