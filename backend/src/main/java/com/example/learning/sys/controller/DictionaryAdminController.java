package com.example.learning.sys.controller;

import com.example.learning.common.ApiResult;
import com.example.learning.sys.entity.SysDictItem;
import com.example.learning.sys.entity.SysDictType;
import com.example.learning.sys.service.DictionaryService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 字典管理端接口：只有系统管理员（system:ops / ROLE_SYS_ADMIN）可以维护。
 */
@RestController
@RequestMapping("/api/admin/dictionaries")
@RequiredArgsConstructor
@PreAuthorize("hasAnyAuthority('system:ops', 'ROLE_SYS_ADMIN')")
public class DictionaryAdminController {

    private final DictionaryService dictionaryService;

    @GetMapping
    public ApiResult<List<SysDictType>> types() {
        return ApiResult.success(dictionaryService.listTypes(false));
    }

    @PostMapping
    public ApiResult<SysDictType> createType(@RequestBody DictTypeRequest request) {
        return ApiResult.success(dictionaryService.createType(
                request.typeCode(), request.typeName(), request.status(), request.remark()));
    }

    @PutMapping("/{id}")
    public ApiResult<SysDictType> updateType(@PathVariable Long id, @RequestBody DictTypeRequest request) {
        return ApiResult.success(dictionaryService.updateType(
                id, request.typeName(), request.status(), request.remark()));
    }

    @DeleteMapping("/{id}")
    public ApiResult<Void> deleteType(@PathVariable Long id) {
        dictionaryService.deleteType(id);
        return ApiResult.success(null);
    }

    @GetMapping("/{typeCode}/items")
    public ApiResult<List<SysDictItem>> items(@PathVariable String typeCode) {
        return ApiResult.success(dictionaryService.listItems(typeCode, false));
    }

    @PostMapping("/{typeCode}/items")
    public ApiResult<SysDictItem> createItem(@PathVariable String typeCode, @RequestBody DictItemRequest request) {
        return ApiResult.success(dictionaryService.createItem(
                typeCode, request.itemValue(), request.itemLabel(), request.sortOrder(),
                request.status(), request.remark()));
    }

    @PutMapping("/items/{id}")
    public ApiResult<SysDictItem> updateItem(@PathVariable Long id, @RequestBody DictItemRequest request) {
        return ApiResult.success(dictionaryService.updateItem(
                id, request.itemValue(), request.itemLabel(), request.sortOrder(),
                request.status(), request.remark()));
    }

    @DeleteMapping("/items/{id}")
    public ApiResult<Void> deleteItem(@PathVariable Long id) {
        dictionaryService.deleteItem(id);
        return ApiResult.success(null);
    }

    public record DictTypeRequest(String typeCode, String typeName, Boolean status, String remark) {
    }

    public record DictItemRequest(String itemValue, String itemLabel, Integer sortOrder,
                                  Boolean status, String remark) {
    }
}
