package verify;
import org.spongepowered.asm.service.*;
import java.util.*;
@SuppressWarnings("unchecked")
public class Props implements IGlobalPropertyService {
 private record Key(String name) implements IPropertyKey{}
 private static final Map<IPropertyKey,Object> M=new HashMap<>();
 public IPropertyKey resolveKey(String k){return new Key(k);}
 public <T>T getProperty(IPropertyKey k){return (T)M.get(k);}
 public <T>T getProperty(IPropertyKey k,T def){return (T)M.getOrDefault(k,def);}
 public void setProperty(IPropertyKey k,Object v){M.put(k,v);}
 public String getPropertyString(IPropertyKey k,String def){return String.valueOf(M.getOrDefault(k,def));}
}
