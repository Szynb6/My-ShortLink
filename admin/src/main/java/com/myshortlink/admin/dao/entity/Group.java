package com.myshortlink.admin.dao.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_group")
public class Group {

    @TableId
    private Long id;
    private String gid;
    private String name;
    private String username;
    private Integer sortOrder;
    private LocalDateTime updateTime;
    private Integer delFlag;
}
