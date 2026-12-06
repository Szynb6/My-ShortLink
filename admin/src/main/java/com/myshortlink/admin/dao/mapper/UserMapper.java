package com.myshortlink.admin.dao.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.myshortlink.admin.dao.entity.User;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface UserMapper extends BaseMapper<User> {

    @Select("SELECT id FROM t_user WHERE username = #{username} AND del_flag = 0 FOR UPDATE")
    Long lockActiveUser(@Param("username") String username);
}
