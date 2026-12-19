package com.example.learning.sys.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 字典项，例如 resource_type 下的 DOC / MINDMAP。
 */
@Data
@TableName("sys_dict_item")
public class SysDictItem {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String typeCode;

    private String itemValue;

    private String itemLabel;

    private Integer sortOrder;

    private Boolean status;

    private String remark;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
