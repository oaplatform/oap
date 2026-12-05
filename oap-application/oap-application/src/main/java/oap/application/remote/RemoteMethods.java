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

package oap.application.remote;

import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Method resolution and signature rules for codecs without Java type information on the wire
 * (methods are identified by name and arity, values must be of the codec native types).
 */
public final class RemoteMethods {
    private final Predicate<Class<?>> nativeType;
    /**
     * Only resolved methods: names come from the network, unsuccessful lookups must not grow the cache.
     */
    private final ConcurrentHashMap<Key, Method> cache = new ConcurrentHashMap<>();

    public RemoteMethods( Predicate<Class<?>> nativeType ) {
        this.nativeType = nativeType;
    }

    /**
     * @return raw type of a value transferred by {@code method}: the return type,
     * the element type of a {@link Stream} or the value type of a {@link CompletableFuture}; {@code Void.class} for {@code void}
     */
    public static Class<?> valueType( Method method ) {
        Class<?> returnType = method.getReturnType();
        if( returnType == void.class ) return Void.class;
        if( isStream( method ) || CompletableFuture.class.isAssignableFrom( returnType ) ) {
            Class<?> type = typeArgument( method.getGenericReturnType() );
            return type != null ? type : Object.class;
        }
        return returnType;
    }

    public static boolean isStream( Method method ) {
        return Stream.class.isAssignableFrom( method.getReturnType() );
    }

    public static boolean isRemote( Method method ) {
        return method.getDeclaringClass() != Object.class
            && !method.isDefault()
            && !method.isBridge()
            && !method.isSynthetic()
            && !Modifier.isStatic( method.getModifiers() );
    }

    @Nullable
    private static Class<?> typeArgument( Type type ) {
        if( type instanceof ParameterizedType pt && pt.getActualTypeArguments().length == 1 ) {
            Type arg = pt.getActualTypeArguments()[0];
            if( arg instanceof Class<?> c ) return c;
            if( arg instanceof ParameterizedType apt && apt.getRawType() instanceof Class<?> c ) return c;
        }
        return null;
    }

    public boolean isNative( Class<?> type ) {
        return nativeType.test( type );
    }

    /**
     * Finds the public method of {@code serviceClass} by name and number of parameters.
     * Only methods whose parameters are all of the native types are considered.
     */
    public Method find( Class<?> serviceClass, String name, int arity ) throws NoSuchMethodException {
        Key key = new Key( serviceClass, name, arity );
        Method method = cache.get( key );
        if( method != null ) return method;

        Optional<Method> found = lookup( key );
        if( found.isEmpty() ) {
            throw new NoSuchMethodException( serviceClass.getName() + "#" + name + "/" + arity + " not found or ambiguous" );
        }
        cache.putIfAbsent( key, found.get() );
        return found.get();
    }

    private Optional<Method> lookup( Key key ) {
        Method found = null;
        for( Method method : key.serviceClass.getMethods() ) {
            if( !isRemote( method ) || !method.getName().equals( key.name ) || method.getParameterCount() != key.arity ) continue;
            if( !allNative( method.getParameterTypes() ) ) continue;
            if( found != null ) return Optional.empty();
            found = method;
        }
        return Optional.ofNullable( found );
    }

    private boolean allNative( Class<?>[] types ) {
        for( Class<?> type : types ) {
            if( !nativeType.test( type ) ) return false;
        }
        return true;
    }

    /**
     * Rules: no overloaded methods; parameters are native; the result is {@code void}, a native type,
     * {@code Stream<native>} or {@code CompletableFuture<native|Void>}.
     */
    public List<String> validate( Class<?> remoteInterface, String codec ) {
        List<String> errors = new ArrayList<>();
        Map<String, Method> names = new HashMap<>();

        for( Method method : remoteInterface.getMethods() ) {
            if( !isRemote( method ) ) continue;

            String id = remoteInterface.getName() + "#" + method.getName();
            Method prev = names.putIfAbsent( method.getName(), method );
            if( prev != null ) {
                errors.add( "remote codec '" + codec + "': overloaded method " + id + " is not supported" );
            }

            for( Class<?> type : method.getParameterTypes() ) {
                if( !nativeType.test( type ) ) {
                    errors.add( "remote codec '" + codec + "': " + id + " parameter type " + type.getName() + " is not supported" );
                }
            }

            Class<?> returnType = method.getReturnType();
            if( returnType == void.class || returnType == Void.class ) continue;

            Class<?> valueType = valueType( method );
            boolean voidFuture = valueType == Void.class && CompletableFuture.class.isAssignableFrom( returnType );
            if( !voidFuture && !nativeType.test( valueType ) ) {
                errors.add( "remote codec '" + codec + "': " + id + " return type " + method.getGenericReturnType().getTypeName() + " is not supported" );
            }
        }

        return errors;
    }

    private record Key( Class<?> serviceClass, String name, int arity ) {}
}
