package com.myshortlink.project.dao.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@TableName("short_link")
@Getter
@Setter
public class ShortLink {

    @TableId
    private Long id;

    private String shortUri;
    private String originUrl;
    private String gid;
    private Integer createdType;
    private Integer validDateType;
    private LocalDateTime validDate;
    private String description;

    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    private LocalDateTime createdAt;

}
