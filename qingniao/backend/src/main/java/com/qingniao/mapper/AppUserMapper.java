package com.qingniao.mapper;

import com.qingniao.entity.AppUser;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface AppUserMapper {
    @Select("SELECT * FROM app_user WHERE username = #{username}")
    AppUser findByUsername(String username);

    @Select("SELECT * FROM app_user WHERE id = #{id}")
    AppUser findById(Long id);

    @Select("SELECT * FROM app_user WHERE role = #{role}")
    List<AppUser> findByRole(String role);

    @Update("UPDATE app_user SET letters_replied = letters_replied + 1 WHERE id = #{id}")
    int incrementLettersReplied(Long id);

    @Update("UPDATE app_user SET badges = #{badges} WHERE id = #{id}")
    void updateBadges(@Param("id") Long id, @Param("badges") String badges);
}
