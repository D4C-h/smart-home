package edu.home.data;

import org.apache.ibatis.annotations.*;

@Mapper
public interface AccountMapper {
    record Account(String username, String salt, String hash, int iterations) {}

    @Select("SELECT username, salt, password_hash, iterations FROM home_account WHERE username = #{name}")
    Account find(@Param("name") String name);

    @Insert("INSERT INTO home_account(username,salt,password_hash,iterations) VALUES(#{username},#{salt},#{hash},#{iterations})")
    void insert(Account account);
}
