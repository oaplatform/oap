/*
 * The MIT License (MIT)
 *
 * Copyright (c) Open Application Platform Authors
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

package oap.json.ext;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.ToString;
import lombok.extern.slf4j.Slf4j;
import oap.configuration.ConfigurationLoader;
import oap.json.ClassDeserializer;
import oap.json.ext.ExtDeserializer.Configuration.ClassConfiguration;
import tools.jackson.core.JsonParser;
import tools.jackson.core.TokenStreamContext;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.BeanProperty;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;
import tools.jackson.databind.deser.std.StdDeserializer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
public class ExtDeserializer extends StdDeserializer<Ext> {
    private static volatile HashMap<String, ClassConfiguration> extmap;

    /**
     * Owner class and field of the deserialized property, set by {@link #createContextual}.
     * The owner comes from the property, not from the parsed bean: a bean built through a
     * {@code @JsonCreator} (or a record) does not exist while its properties are read.
     */
    private final Class<?> owner;
    private final String field;
    private final Class<?> implementation;

    protected ExtDeserializer() {
        this( Ext.class );
    }

    public ExtDeserializer( Class clazz ) {
        this( clazz, null, null );
    }

    private ExtDeserializer( Class<?> clazz, Class<?> owner, String field ) {
        super( clazz );
        this.owner = owner;
        this.field = field;
        this.implementation = owner != null ? extensionOf( owner, field ) : null;
    }

    private static void init() {
        if( extmap == null ) {
            synchronized( ExtDeserializer.class ) {
                if( extmap == null ) {
                    extmap = new HashMap<>();
                    List<Configuration> conf = ConfigurationLoader.read( ExtDeserializer.class, new TypeReference<>() {} );
                    for( Configuration c : conf ) {
                        for( ClassConfiguration cc : c.config ) {
                            String key = extensionKey( cc.clazz, cc.field );
                            ClassConfiguration oldConf = extmap.get( key );
                            if( oldConf != null && oldConf.disableOverwrite ) continue;
                            extmap.put( key, cc );
                            log.debug( "add ext rule: {} = {}", key, cc.implementation );
                        }
                    }
                    log.trace( "mapped extensions: {}", extmap );
                }
            }
        }
    }

    private static String extensionKey( Class<?> clazz, String field ) {
        return clazz.getName() + "#" + field;
    }

    public static Class<?> extensionOf( Class<?> clazz, String field ) {
        init();

        ClassConfiguration classConfiguration = extmap.get( extensionKey( clazz, field ) );
        if( classConfiguration != null ) return classConfiguration.implementation;
        return null;
    }

    @SuppressWarnings( "rawtypes" )
    public static Map<Class, ExtDeserializer> getDeserializers() {
        init();

        HashMap<Class, ExtDeserializer> ret = new HashMap<>();

        ret.put( Ext.class, new ExtDeserializer() );
        for( ClassConfiguration c : extmap.values() ) {
            if( c.abstractClass == null ) continue;
            Class<?> clazz = c.abstractClass;

            ret.put( clazz, new ExtDeserializer( c.implementation ) );
        }

        return ret;
    }

    @Override
    public ValueDeserializer<?> createContextual( DeserializationContext ctxt, BeanProperty property ) {
        if( property == null || property.getMember() == null ) return this;

        return new ExtDeserializer( handledType(), property.getMember().getDeclaringClass(), property.getName() );
    }

    @Override
    public Ext deserialize( JsonParser jsonParser, DeserializationContext ctxt ) {
        TokenStreamContext contextParent = jsonParser.streamReadContext().getParent();
        Object currentValue = contextParent != null ? contextParent.currentValue() : null;

        Class<?> impl = currentValue != null ? extensionOf( currentValue.getClass(), contextParent.currentName() ) : null;
        if( impl == null ) impl = implementation;

        if( impl == null ) {
            log.trace( "extension class lookup failed for {}#{} (property {}#{})",
                currentValue != null ? currentValue.getClass() : null,
                contextParent != null ? contextParent.currentName() : null,
                owner, field );
            jsonParser.skipChildren();
            return null;
        }

        return ( Ext ) jsonParser.readValueAs( impl );
    }

    @ToString
    public static class Configuration extends ConfigurationLoader.Configuration<ArrayList<ClassConfiguration>> {
        @ToString
        public static class ClassConfiguration {
            @JsonProperty( "class" )
            @JsonDeserialize( using = ClassDeserializer.class )
            public Class<?> clazz;
            public String field;
            public boolean disableOverwrite;
            @JsonDeserialize( using = ClassDeserializer.class )
            public Class<?> implementation;
            @JsonProperty( "abstract" )
            @JsonDeserialize( using = ClassDeserializer.class )
            public Class<?> abstractClass = null;
        }
    }
}
