package edu.home.data;

import edu.home.models.RoomSample;
import org.apache.ibatis.annotations.*;
import java.util.List;

@Mapper
public interface RoomSampleMapper {
    @Insert("""
        INSERT INTO room_sample (room_id,sampled_at,indoor,humidity,lux,occupied)
        VALUES (#{id},#{s.time},#{s.indoor},#{s.humidity},#{s.lux},#{s.occupied})
        """)
    void insert(@Param("id") String id,@Param("s") RoomSample sample);

    @Select("""
        SELECT sampled_at,indoor,humidity,lux,occupied FROM room_sample
        WHERE room_id=#{id} AND sampled_at>=#{since} ORDER BY sampled_at
        """)
    @ConstructorArgs({
        @Arg(column="sampled_at",javaType=long.class),
        @Arg(column="indoor",javaType=double.class),
        @Arg(column="humidity",javaType=double.class),
        @Arg(column="lux",javaType=int.class),
        @Arg(column="occupied",javaType=boolean.class)
    })
    List<RoomSample> history(@Param("id") String id,@Param("since") long since);

    @Delete("DELETE FROM room_sample WHERE sampled_at < #{cutoff}")
    void expire(@Param("cutoff") long cutoff);

    @Delete("DELETE FROM room_sample WHERE room_id=#{id}")
    void remove(@Param("id") String id);
}
