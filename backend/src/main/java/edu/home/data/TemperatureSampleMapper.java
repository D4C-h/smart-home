package edu.home.data;
import edu.home.models.TemperatureSample;

import java.util.List;
import org.apache.ibatis.annotations.Arg;
import org.apache.ibatis.annotations.ConstructorArgs;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface TemperatureSampleMapper {
    @Insert("""
        INSERT INTO temperature_sample (device_id, sampled_at, actual_temp, target_temp)
        VALUES (#{deviceId}, #{time}, #{actual}, #{target})
        """)
    void insert(@Param("deviceId") String deviceId, @Param("time") long time,
        @Param("actual") double actual, @Param("target") double target);

    @Select("""
        SELECT sampled_at, actual_temp, target_temp FROM temperature_sample
        WHERE device_id = #{deviceId} AND sampled_at >= #{since}
        ORDER BY sampled_at
        """)
    @ConstructorArgs({
        @Arg(column = "sampled_at", javaType = long.class),
        @Arg(column = "actual_temp", javaType = double.class),
        @Arg(column = "target_temp", javaType = double.class)
    })
    List<TemperatureSample> history(@Param("deviceId") String deviceId, @Param("since") long since);

    @Delete("DELETE FROM temperature_sample WHERE sampled_at < #{cutoff}")
    void deleteBefore(@Param("cutoff") long cutoff);

    @Delete("DELETE FROM temperature_sample WHERE device_id = #{deviceId}")
    void deleteByDevice(@Param("deviceId") String deviceId);
}
