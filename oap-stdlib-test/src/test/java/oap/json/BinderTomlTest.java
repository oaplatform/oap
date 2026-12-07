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

package oap.json;

import oap.reflect.Coercions;
import oap.reflect.Reflect;
import oap.reflect.TypeRef;
import org.testng.annotations.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

public class BinderTomlTest {
    @Test
    public void unmarshal() {
        var obj = Binder.toml.unmarshal( Bean.class, """
            name = "n1"
            tags = ["a", "b"]

            [test]
            b = 10
            """ );

        assertThat( obj.name ).isEqualTo( "n1" );
        assertThat( obj.tags ).containsExactly( "a", "b" );
        assertThat( obj.test.b ).isEqualTo( 10 );
    }

    @Test
    public void marshalUnmarshal() {
        var bean = new Bean();
        bean.name = "n1";
        bean.tags.add( "a" );
        bean.test = new Bean.Test1();
        bean.test.b = 10;

        var toml = Binder.toml.marshal( bean );

        assertThat( Binder.toml.unmarshal( Bean.class, toml ) ).usingRecursiveComparison().isEqualTo( bean );
    }

    @Test
    public void format() {
        assertThat( Binder.Format.of( "conf/test.toml", true ) ).isEqualTo( Binder.Format.TOML );
        assertThat( Binder.Format.of( "conf/test.toml", true ).binder ).isSameAs( Binder.toml );
    }

    @Test
    public void coercion() {
        var bean = ( Bean ) Coercions.castFunction( Reflect.reflect( new TypeRef<Bean>() {} ), "toml(name = \"n1\")" );

        assertThat( bean.name ).isEqualTo( "n1" );
    }

    public static class Bean {
        public String name;
        public List<String> tags = new ArrayList<>();
        public Test1 test;

        public static class Test1 {
            public int b;
        }
    }
}
