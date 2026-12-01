package edu.home.data;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.stereotype.Component;
import java.util.List;
@Component
public class Records {
    private final HomeRecordMapper mapper;
    private final ObjectMapper json;
    Records(HomeRecordMapper mapper,ObjectMapper json){this.mapper=mapper;this.json=json;}
    public ObjectNode object(){return json.createObjectNode();}
    private ObjectNode decode(String raw){
        try{return (ObjectNode)json.readTree(raw);}catch(Exception e){throw new IllegalStateException(e);}
    }
    public ObjectNode get(String key){
        String payload=mapper.find(key);
        return payload==null?object():decode(payload);
    }
    public List<ObjectNode> list(String prefix){
        String literal=prefix.replace("!","!!").replace("_","!_").replace("%","!%");
        return mapper.findByPattern(literal+"%").stream().map(this::decode).toList();
    }
    public void put(String key,ObjectNode value){
        String payload=value.toString();
        if(mapper.update(key,payload)==0)mapper.insert(key,payload);
    }
    public void remove(String key){mapper.delete(key);}
    public void lockWrites(){
        if(mapper.lock("mutex")==null)throw new EmptyResultDataAccessException(1);
    }
}
