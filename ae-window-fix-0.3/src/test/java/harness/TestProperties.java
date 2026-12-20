package harness;

import java.util.HashMap;
import java.util.Map;
import org.spongepowered.asm.service.IGlobalPropertyService;
import org.spongepowered.asm.service.IPropertyKey;

@SuppressWarnings("unchecked")
public final class TestProperties implements IGlobalPropertyService {
    private record Key(String name) implements IPropertyKey {}
    private final Map<IPropertyKey,Object> values = new HashMap<>();
    public IPropertyKey resolveKey(String name) { return new Key(name); }
    public <T> T getProperty(IPropertyKey key) { return (T) values.get(key); }
    public void setProperty(IPropertyKey key, Object value) { values.put(key,value); }
    public <T> T getProperty(IPropertyKey key,T other) { return (T) values.getOrDefault(key,other); }
    public String getPropertyString(IPropertyKey key,String other) { return String.valueOf(values.getOrDefault(key,other)); }
}
