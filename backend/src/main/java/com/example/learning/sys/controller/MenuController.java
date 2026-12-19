package com.example.learning.sys.controller;

import com.example.learning.common.ApiResult;
import com.example.learning.sys.entity.SysMenu;
import com.example.learning.sys.service.MenuService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 当前登录用户的动态菜单树。
 */
@RestController
@RequestMapping("/api/menus")
@RequiredArgsConstructor
public class MenuController {

    private final MenuService menuService;

    @GetMapping
    public ApiResult<List<SysMenu>> menus(Authentication authentication) {
        return ApiResult.success(menuService.listForUser(authentication));
    }
}
