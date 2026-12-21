package com.example.learning.sys.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.learning.common.BizException;
import com.example.learning.sys.entity.SysDictItem;
import com.example.learning.sys.entity.SysDictType;
import com.example.learning.sys.mapper.SysDictItemMapper;
import com.example.learning.sys.mapper.SysDictTypeMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 数据字典服务（MyBatis-Plus）。
 *
 * <p>字典项按 typeCode 分组；读取接口只返回启用项，管理端接口可维护全部数据。
 */
@Service
@RequiredArgsConstructor
public class DictionaryService {

    private final SysDictTypeMapper typeMapper;
    private final SysDictItemMapper itemMapper;

    public List<SysDictType> listTypes(boolean onlyEnabled) {
        LambdaQueryWrapper<SysDictType> query = new LambdaQueryWrapper<SysDictType>()
                .orderByAsc(SysDictType::getId);
        if (onlyEnabled) {
            query.eq(SysDictType::getStatus, true);
        }
        return typeMapper.selectList(query);
    }

    public List<SysDictItem> listItems(String typeCode, boolean onlyEnabled) {
        LambdaQueryWrapper<SysDictItem> query = new LambdaQueryWrapper<SysDictItem>()
                .eq(SysDictItem::getTypeCode, typeCode)
                .orderByAsc(SysDictItem::getSortOrder)
                .orderByAsc(SysDictItem::getId);
        if (onlyEnabled) {
            query.eq(SysDictItem::getStatus, true);
        }
        return itemMapper.selectList(query);
    }

    public SysDictType requireType(Long id) {
        SysDictType type = typeMapper.selectById(id);
        if (type == null) {
            throw new BizException(404, "字典类型不存在");
        }
        return type;
    }

    public SysDictItem requireItem(Long id) {
        SysDictItem item = itemMapper.selectById(id);
        if (item == null) {
            throw new BizException(404, "字典项不存在");
        }
        return item;
    }

    @Transactional
    public SysDictType createType(String typeCode, String typeName, Boolean status, String remark) {
        String code = trim(typeCode);
        String name = trim(typeName);
        if (!StringUtils.hasText(code)) {
            throw new BizException(400, "字典类型编码不能为空");
        }
        if (!StringUtils.hasText(name)) {
            throw new BizException(400, "字典类型名称不能为空");
        }
        Long count = typeMapper.selectCount(new LambdaQueryWrapper<SysDictType>()
                .eq(SysDictType::getTypeCode, code));
        if (count != null && count > 0) {
            throw new BizException(400, "字典类型编码已存在：" + code);
        }
        LocalDateTime now = LocalDateTime.now();
        SysDictType type = new SysDictType();
        type.setTypeCode(code);
        type.setTypeName(name);
        type.setStatus(status == null || status);
        type.setRemark(trim(remark));
        type.setCreatedAt(now);
        type.setUpdatedAt(now);
        typeMapper.insert(type);
        return type;
    }

    @Transactional
    public SysDictType updateType(Long id, String typeName, Boolean status, String remark) {
        SysDictType type = requireType(id);
        if (StringUtils.hasText(typeName)) {
            type.setTypeName(typeName.trim());
        }
        if (status != null) {
            type.setStatus(status);
        }
        type.setRemark(trim(remark));
        type.setUpdatedAt(LocalDateTime.now());
        typeMapper.updateById(type);
        return type;
    }

    @Transactional
    public void deleteType(Long id) {
        SysDictType type = requireType(id);
        itemMapper.delete(new LambdaQueryWrapper<SysDictItem>()
                .eq(SysDictItem::getTypeCode, type.getTypeCode()));
        typeMapper.deleteById(id);
    }

    @Transactional
    public SysDictItem createItem(String typeCode, String itemValue, String itemLabel,
                                  Integer sortOrder, Boolean status, String remark) {
        requireTypeByCode(typeCode);
        String value = trim(itemValue);
        String label = trim(itemLabel);
        if (!StringUtils.hasText(value)) {
            throw new BizException(400, "字典项值不能为空");
        }
        if (!StringUtils.hasText(label)) {
            throw new BizException(400, "字典项标签不能为空");
        }
        Long count = itemMapper.selectCount(new LambdaQueryWrapper<SysDictItem>()
                .eq(SysDictItem::getTypeCode, typeCode)
                .eq(SysDictItem::getItemValue, value));
        if (count != null && count > 0) {
            throw new BizException(400, "该字典类型下已存在相同值：" + value);
        }
        LocalDateTime now = LocalDateTime.now();
        SysDictItem item = new SysDictItem();
        item.setTypeCode(typeCode);
        item.setItemValue(value);
        item.setItemLabel(label);
        item.setSortOrder(sortOrder == null ? 0 : sortOrder);
        item.setStatus(status == null || status);
        item.setRemark(trim(remark));
        item.setCreatedAt(now);
        item.setUpdatedAt(now);
        itemMapper.insert(item);
        return item;
    }

    @Transactional
    public SysDictItem updateItem(Long id, String itemValue, String itemLabel,
                                  Integer sortOrder, Boolean status, String remark) {
        SysDictItem item = requireItem(id);
        if (StringUtils.hasText(itemValue)) {
            Long count = itemMapper.selectCount(new LambdaQueryWrapper<SysDictItem>()
                    .eq(SysDictItem::getTypeCode, item.getTypeCode())
                    .eq(SysDictItem::getItemValue, itemValue.trim())
                    .ne(SysDictItem::getId, id));
            if (count != null && count > 0) {
                throw new BizException(400, "该字典类型下已存在相同值：" + itemValue);
            }
            item.setItemValue(itemValue.trim());
        }
        if (StringUtils.hasText(itemLabel)) {
            item.setItemLabel(itemLabel.trim());
        }
        if (sortOrder != null) {
            item.setSortOrder(sortOrder);
        }
        if (status != null) {
            item.setStatus(status);
        }
        item.setRemark(trim(remark));
        item.setUpdatedAt(LocalDateTime.now());
        itemMapper.updateById(item);
        return item;
    }

    @Transactional
    public void deleteItem(Long id) {
        requireItem(id);
        itemMapper.deleteById(id);
    }

    private SysDictType requireTypeByCode(String typeCode) {
        SysDictType type = typeMapper.selectOne(new LambdaQueryWrapper<SysDictType>()
                .eq(SysDictType::getTypeCode, typeCode));
        if (type == null) {
            throw new BizException(404, "字典类型不存在：" + typeCode);
        }
        return type;
    }

    private static String trim(String value) {
        return value == null ? null : value.trim();
    }
}
