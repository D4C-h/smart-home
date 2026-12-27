package edu.home.data;

import org.apache.ibatis.annotations.*;

@Mapper
public interface AccountMapper {
    record Account(String username, String salt, String hash, int iterations) {}

    @Select("SELECT username, salt, password_hash, iterations FROM home_account WHERE username = #{name}")
    Account find(@Param("name") String name);

    @Select("SELECT username FROM home_account ORDER BY username")
    java.util.List<String> usernames();

    @Select("SELECT COUNT(*) FROM home_admin WHERE username = #{name}")
    int granted(@Param("name") String name);

    @Insert("INSERT INTO home_admin(username) VALUES(#{name})")
    void grant(@Param("name") String name);

    @Delete("DELETE FROM home_admin WHERE username = #{name}")
    void revoke(@Param("name") String name);

    @Insert("INSERT INTO home_account(username,salt,password_hash,iterations) VALUES(#{username},#{salt},#{hash},#{iterations})")
    void insert(Account account);
}
