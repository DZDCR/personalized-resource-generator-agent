package com.example.learning.sys.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.learning.common.BizException;
import com.example.learning.sys.entity.SysMenu;
import com.example.learning.sys.mapper.SysMenuMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 动态菜单服务（MyBatis-Plus）。
 *
 * <p>菜单树来自 sys_menu；用户端接口按当前 JWT 的权限码过滤，管理端接口可维护全部菜单。
 */
@Service
@RequiredArgsConstructor
public class MenuService {

    private static final String SUPER_ROLE = "ROLE_SYS_ADMIN";

    private final SysMenuMapper menuMapper;

    /** 当前用户可见的菜单树。 */
    public List<SysMenu> listForUser(Authentication authentication) {
        Set<String> authorities = new LinkedHashSet<>();
        if (authentication != null) {
            for (GrantedAuthority authority : authentication.getAuthorities()) {
                authorities.add(authority.getAuthority());
            }
        }
        boolean superAdmin = authorities.contains(SUPER_ROLE);

        List<SysMenu> all = menuMapper.selectList(new LambdaQueryWrapper<SysMenu>()
                .orderByAsc(SysMenu::getSortOrder)
                .orderByAsc(SysMenu::getId));
        List<SysMenu> visible = all.stream()
                .filter(menu -> Boolean.TRUE.equals(menu.getStatus()))
                .filter(menu -> Boolean.TRUE.equals(menu.getVisible()))
                .filter(menu -> superAdmin || permitted(menu, authorities))
                .toList();
        List<SysMenu> tree = buildTree(visible);
        pruneEmptyGroups(tree);
        return tree;
    }

    /** 管理端完整菜单树（含隐藏、停用项）。 */
    public List<SysMenu> listAdminTree() {
        List<SysMenu> all = menuMapper.selectList(new LambdaQueryWrapper<SysMenu>()
                .orderByAsc(SysMenu::getSortOrder)
                .orderByAsc(SysMenu::getId));
        return buildTree(all);
    }

    public SysMenu require(Long id) {
        SysMenu menu = menuMapper.selectById(id);
        if (menu == null) {
            throw new BizException(404, "菜单不存在");
        }
        return menu;
    }

    @Transactional
    public SysMenu create(Long parentId, String name, String path, String component, String icon,
                          Integer sortOrder, String permissionCode, Boolean visible, Boolean status) {
        if (!StringUtils.hasText(name)) {
            throw new BizException(400, "菜单名称不能为空");
        }
        if (parentId != null) {
            require(parentId);
        }
        LocalDateTime now = LocalDateTime.now();
        SysMenu menu = new SysMenu();
        menu.setParentId(parentId);
        menu.setName(name.trim());
        menu.setPath(trim(path));
        menu.setComponent(trim(component));
        menu.setIcon(trim(icon));
        menu.setSortOrder(sortOrder == null ? 0 : sortOrder);
        menu.setPermissionCode(trim(permissionCode));
        menu.setVisible(visible == null || visible);
        menu.setStatus(status == null || status);
        menu.setCreatedAt(now);
        menu.setUpdatedAt(now);
        menuMapper.insert(menu);
        return menu;
    }

    @Transactional
    public SysMenu update(Long id, Long parentId, String name, String path, String component, String icon,
                          Integer sortOrder, String permissionCode, Boolean visible, Boolean status) {
        SysMenu menu = require(id);
        if (parentId != null) {
            if (parentId.equals(id) || isDescendant(parentId, id)) {
                throw new BizException(400, "上级菜单不能是自身或自己的子菜单");
            }
            require(parentId);
        }
        if (StringUtils.hasText(name)) {
            menu.setName(name.trim());
        }
        menu.setParentId(parentId);
        menu.setPath(trim(path));
        menu.setComponent(trim(component));
        menu.setIcon(trim(icon));
        if (sortOrder != null) {
            menu.setSortOrder(sortOrder);
        }
        menu.setPermissionCode(trim(permissionCode));
        if (visible != null) {
            menu.setVisible(visible);
        }
        if (status != null) {
            menu.setStatus(status);
        }
        menu.setUpdatedAt(LocalDateTime.now());
        menuMapper.updateById(menu);
        return menu;
    }

    @Transactional
    public void delete(Long id) {
        require(id);
        Long childCount = menuMapper.selectCount(new LambdaQueryWrapper<SysMenu>()
                .eq(SysMenu::getParentId, id));
        if (childCount != null && childCount > 0) {
            throw new BizException(400, "请先删除该菜单下的子菜单");
        }
        menuMapper.deleteById(id);
    }

    private boolean permitted(SysMenu menu, Set<String> authorities) {
        return !StringUtils.hasText(menu.getPermissionCode())
                || authorities.contains(menu.getPermissionCode());
    }

    private List<SysMenu> buildTree(List<SysMenu> menus) {
        Map<Long, SysMenu> byId = new LinkedHashMap<>();
        for (SysMenu menu : menus) {
            menu.setChildren(new ArrayList<>());
            byId.put(menu.getId(), menu);
        }
        List<SysMenu> roots = new ArrayList<>();
        for (SysMenu menu : menus) {
            SysMenu parent = menu.getParentId() == null ? null : byId.get(menu.getParentId());
            if (parent == null) {
                // 上级不可见时整棵子树都不渲染，避免出现没有入口的孤儿菜单
                if (menu.getParentId() == null) {
                    roots.add(menu);
                }
            } else {
                parent.getChildren().add(menu);
            }
        }
        sortRecursively(roots);
        return roots;
    }

    private void sortRecursively(List<SysMenu> menus) {
        Comparator<SysMenu> comparator = Comparator
                .comparing((SysMenu menu) -> menu.getSortOrder() == null ? 0 : menu.getSortOrder())
                .thenComparing(menu -> menu.getId() == null ? 0L : menu.getId());
        menus.sort(comparator);
        for (SysMenu menu : menus) {
            if (menu.getChildren() != null && !menu.getChildren().isEmpty()) {
                sortRecursively(menu.getChildren());
            }
        }
    }

    private void pruneEmptyGroups(List<SysMenu> menus) {
        for (SysMenu menu : menus) {
            if (menu.getChildren() != null) {
                pruneEmptyGroups(menu.getChildren());
            }
            boolean group = !StringUtils.hasText(menu.getPath());
            boolean hasChildren = menu.getChildren() != null && !menu.getChildren().isEmpty();
            if (group && !hasChildren) {
                menu.setChildren(new ArrayList<>());
            }
        }
        menus.removeIf(menu -> !StringUtils.hasText(menu.getPath())
                && (menu.getChildren() == null || menu.getChildren().isEmpty()));
    }

    /** 判断 candidateId 是否位于 ancestorId 的子树中。 */
    private boolean isDescendant(Long candidateId, Long ancestorId) {
        Set<Long> visited = new LinkedHashSet<>();
        Long current = candidateId;
        while (current != null && visited.add(current)) {
            if (current.equals(ancestorId)) {
                return true;
            }
            SysMenu currentMenu = menuMapper.selectById(current);
            current = currentMenu == null ? null : currentMenu.getParentId();
        }
        return false;
    }

    private static String trim(String value) {
        return value == null ? null : value.trim();
    }
}
