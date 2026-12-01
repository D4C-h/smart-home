package edu.home.data;

import java.util.List;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
interface HomeRecordMapper {
    @Select("SELECT payload FROM home_record WHERE record_key = #{key}")
    String find(@Param("key") String key);

    @Select("SELECT payload FROM home_record WHERE record_key LIKE #{pattern} ESCAPE '!' ORDER BY record_key DESC")
    List<String> findByPattern(@Param("pattern") String pattern);

    @Update("UPDATE home_record SET payload = #{payload} WHERE record_key = #{key}")
    int update(@Param("key") String key, @Param("payload") String payload);

    @Insert("INSERT INTO home_record (record_key, payload) VALUES (#{key}, #{payload})")
    void insert(@Param("key") String key, @Param("payload") String payload);

    @Delete("DELETE FROM home_record WHERE record_key = #{key}")
    void delete(@Param("key") String key);

    @Select("SELECT record_key FROM home_record WHERE record_key = #{key} FOR UPDATE")
    String lock(@Param("key") String key);
}
