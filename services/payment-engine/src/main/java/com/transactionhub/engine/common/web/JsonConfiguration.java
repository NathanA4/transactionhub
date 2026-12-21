package com.transactionhub.engine.common.web;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.JacksonModule;
import tools.jackson.databind.deser.jdk.StringDeserializer;
import tools.jackson.databind.exc.InvalidFormatException;
import tools.jackson.databind.module.SimpleModule;

@Configuration(proxyBeanMethods = false)
class JsonConfiguration {

    /** PostgreSQL cannot store the NUL character, so text containing it is rejected as soon as it arrives. */
    @Bean
    JacksonModule rejectNulCharacters() {
        return new SimpleModule("reject-nul-characters").addDeserializer(String.class, new NoNulStrings());
    }

    static final class NoNulStrings extends StringDeserializer {

        @Override
        public String deserialize(JsonParser parser, DeserializationContext context) {
            String value = super.deserialize(parser, context);
            if (value != null && value.indexOf('\0') >= 0) {
                throw InvalidFormatException.from(parser, "Text must not contain NUL characters", value, String.class);
            }
            return value;
        }
    }
}
