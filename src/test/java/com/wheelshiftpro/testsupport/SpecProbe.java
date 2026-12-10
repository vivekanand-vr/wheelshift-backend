package com.wheelshiftpro.testsupport;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Root;
import org.mockito.Mockito;
import org.mockito.stubbing.Answer;
import org.springframework.data.jpa.domain.Specification;

import java.lang.reflect.Field;
import java.lang.reflect.ParameterizedType;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Runs a {@link Specification} against mock criteria objects without a database. Every attribute path the
 * specification navigates ({@code root.get("a").get("b")}, joins) is checked against the entity's real fields, so
 * a criteria on an attribute that does not exist fails the test (that bug otherwise shows up only at runtime in
 * Hibernate). Paths and the patterns passed to {@code like} are recorded for assertions.
 */
public final class SpecProbe {

    /** Attribute paths used, e.g. {@code vinNumber}, {@code carModel.make}. */
    public final List<String> paths = new ArrayList<>();
    /** The string patterns passed to {@code CriteriaBuilder.like}. */
    public final List<String> likePatterns = new ArrayList<>();

    private SpecProbe() {
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static <T> SpecProbe run(Specification<T> spec, Class<T> type) {
        SpecProbe probe = new SpecProbe();
        Root root = (Root) probe.pathMock(Root.class, type, "");
        CriteriaQuery query = Mockito.mock(CriteriaQuery.class, Mockito.RETURNS_DEEP_STUBS);
        CriteriaBuilder cb = Mockito.mock(CriteriaBuilder.class, (Answer<Object>) inv -> {
            if (inv.getMethod().getName().equals("like") && inv.getArguments().length >= 2
                    && inv.getArgument(1) instanceof String pattern) {
                probe.likePatterns.add(pattern);
            }
            return Mockito.RETURNS_MOCKS.answer(inv);
        });
        spec.toPredicate(root, query, cb);
        return probe;
    }

    private Object pathMock(Class<?> mockType, Class<?> entityType, String prefix) {
        return Mockito.mock(mockType, (Answer<Object>) inv -> {
            String method = inv.getMethod().getName();
            if ((method.equals("get") || method.equals("join") || method.equals("fetch"))
                    && inv.getArguments().length >= 1 && inv.getArgument(0) instanceof String name) {
                Field field = findField(entityType, name);
                if (field == null) {
                    throw new AssertionError("No attribute '" + name + "' on " + entityType.getSimpleName()
                            + (prefix.isEmpty() ? "" : " (path " + prefix + ")"));
                }
                String path = prefix.isEmpty() ? name : prefix + "." + name;
                paths.add(path);
                Class<?> returnType = inv.getMethod().getReturnType();
                return pathMock(returnType, valueType(field), path);
            }
            return Mockito.RETURNS_MOCKS.answer(inv);
        });
    }

    private static Field findField(Class<?> type, String name) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (f.getName().equals(name)) {
                    return f;
                }
            }
        }
        return null;
    }

    /** The field's type, or the element type of a collection field. */
    private static Class<?> valueType(Field field) {
        if (Collection.class.isAssignableFrom(field.getType())
                && field.getGenericType() instanceof ParameterizedType p
                && p.getActualTypeArguments()[0] instanceof Class<?> element) {
            return element;
        }
        return field.getType();
    }
}
