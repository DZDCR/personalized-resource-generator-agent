package com.example.learning.sys.controller;

import com.example.learning.common.ApiResult;
import com.example.learning.sys.entity.SysDictItem;
import com.example.learning.sys.entity.SysDictType;
import com.example.learning.sys.service.DictionaryService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 前端读取字典项。登录用户均可访问，供资源类型、难度等下拉框使用。
 */
@RestController
@RequestMapping("/api/dict")
@RequiredArgsConstructor
public class DictionaryController {

    private final DictionaryService dictionaryService;

    @GetMapping
    public ApiResult<List<SysDictType>> types() {
        return ApiResult.success(dictionaryService.listTypes(true));
    }

    @GetMapping("/{typeCode}")
    public ApiResult<List<SysDictItem>> items(@PathVariable String typeCode) {
        return ApiResult.success(dictionaryService.listItems(typeCode, true));
    }
}
