package org.openelisglobal.report.adhoc;

import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.metamodel.Attribute;
import jakarta.persistence.metamodel.IdentifiableType;
import jakarta.persistence.metamodel.ManagedType;
import jakarta.persistence.metamodel.Metamodel;
import jakarta.persistence.metamodel.PluralAttribute;
import jakarta.persistence.metamodel.SingularAttribute;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;

@Service
public class ReportingMetadataServiceImpl implements ReportingMetadataService {

    private static final Set<String> SENSITIVE_FIELD_NAMES = Set.of("password", "secret", "credential", "credentials",
            "token", "privatekey", "apikey");

    private final EntityManagerFactory entityManagerFactory;
    private volatile Map<String, ReportingEntityMetadata> entities;

    public ReportingMetadataServiceImpl(EntityManagerFactory entityManagerFactory) {
        this.entityManagerFactory = entityManagerFactory;
    }

    @Override
    public List<ReportingEntityMetadata> getAvailableEntities() {
        ensureInitialized();
        return List.copyOf(entities.values());
    }

    @Override
    public Optional<ReportingEntityMetadata> getEntity(String entityName) {
        if (entityName == null) {
            return Optional.empty();
        }
        ensureInitialized();
        ReportingEntityMetadata metadata = entities.get(entityName);
        if (metadata != null) {
            return Optional.of(metadata);
        }
        String requested = entityName.toLowerCase(Locale.ROOT);
        return entities.values().stream()
                .filter(entity -> entity.entityName().toLowerCase(Locale.ROOT).equals(requested)
                        || entity.javaType().getSimpleName().toLowerCase(Locale.ROOT).equals(requested))
                .findFirst();
    }

    @Override
    public List<ReportingFieldMetadata> getFields(String entityName) {
        return getEntity(entityName).map(ReportingEntityMetadata::fields).orElseGet(List::of);
    }

    @Override
    public List<ReportingRelationshipMetadata> getRelationships(String entityName) {
        return getEntity(entityName).map(entity -> relationshipsFor(entity, entityManagerFactory.getMetamodel()))
                .orElseGet(List::of);
    }

    @Override
    public void refresh() {
        synchronized (this) {
            entities = null;
            ensureInitialized();
        }
    }

    private void ensureInitialized() {
        if (entities != null) {
            return;
        }
        synchronized (this) {
            if (entities != null) {
                return;
            }
            entities = discoverEntities(entityManagerFactory.getMetamodel());
        }
    }

    private Map<String, ReportingEntityMetadata> discoverEntities(Metamodel metamodel) {
        Map<String, ReportingEntityMetadata> discovered = new LinkedHashMap<>();
        for (jakarta.persistence.metamodel.EntityType<?> entity : metamodel.getEntities()) {
            String name = entityName(entity);
            List<ReportingFieldMetadata> fields = fieldsFor(entity, metamodel);
            String primaryKey = primaryKey(entity);
            ReportingEntityMetadata metadata = new ReportingEntityMetadata(name, entity.getJavaType(),
                    List.copyOf(fields), primaryKey, ReportingEntityType.ENTITY,
                    reportingEligible(entity.getJavaType()));
            discovered.put(name, metadata);
        }
        return Collections.unmodifiableMap(discovered);
    }

    private List<ReportingFieldMetadata> fieldsFor(ManagedType<?> managedType, Metamodel metamodel) {
        Map<String, ReportingFieldMetadata> fields = new LinkedHashMap<>();
        collectManagedAttributes(managedType, metamodel, fields);
        return List.copyOf(fields.values());
    }

    private void collectManagedAttributes(ManagedType<?> managedType, Metamodel metamodel,
            Map<String, ReportingFieldMetadata> fields) {
        for (Attribute<?, ?> attribute : managedType.getAttributes()) {
            ReportingAttributeType attributeType = attributeType(attribute);
            boolean id = false;
            if (managedType instanceof IdentifiableType<?> identifiableType) {
                try {
                    id = identifiableType.hasSingleIdAttribute()
                            && identifiableType.getId(attribute.getJavaType()) != null
                            && identifiableType.getId(attribute.getJavaType()).getName().equals(attribute.getName());
                } catch (RuntimeException ignored) {
                    id = false;
                }
                if (!id && identifiableType.hasSingleIdAttribute()) {
                    try {
                        id = attribute.getName().equals(identifiableType.getId(attribute.getJavaType()).getName());
                    } catch (RuntimeException ignored) {
                        id = false;
                    }
                }
            }
            if (attribute instanceof SingularAttribute<?, ?> singularAttribute && singularAttribute.isId()) {
                id = true;
            }
            boolean association = attributeType == ReportingAttributeType.ASSOCIATION;
            boolean reportable = attributeType != ReportingAttributeType.EMBEDDED
                    && attributeType != ReportingAttributeType.OTHER && !isSensitiveAttribute(attribute)
                    && (attributeType != ReportingAttributeType.BASIC
                            || isReportableBasicType(attribute.getJavaType()));
            fields.put(attribute.getName(), new ReportingFieldMetadata(attribute.getName(), attribute.getJavaType(),
                    attributeType, id, association, reportable));
        }
    }

    private ReportingAttributeType attributeType(Attribute<?, ?> attribute) {
        return switch (attribute.getPersistentAttributeType()) {
        case BASIC -> ReportingAttributeType.BASIC;
        case EMBEDDED -> ReportingAttributeType.EMBEDDED;
        case MANY_TO_ONE, ONE_TO_ONE, ONE_TO_MANY, MANY_TO_MANY, ELEMENT_COLLECTION ->
            ReportingAttributeType.ASSOCIATION;
        };
    }

    private List<ReportingRelationshipMetadata> relationshipsFor(ReportingEntityMetadata entity, Metamodel metamodel) {
        ManagedType<?> managedType;
        try {
            managedType = metamodel.managedType(entity.javaType());
        } catch (IllegalArgumentException exception) {
            return List.of();
        }
        List<ReportingRelationshipMetadata> relationships = new ArrayList<>();
        for (Attribute<?, ?> attribute : managedType.getAttributes()) {
            if (attributeType(attribute) != ReportingAttributeType.ASSOCIATION) {
                continue;
            }
            Class<?> targetType = targetType(attribute);
            Optional<String> targetEntity = entityNameForType(targetType, metamodel);
            if (targetEntity.isEmpty()) {
                continue;
            }
            String mappedBy = mappedBy(entity.javaType(), attribute.getName());
            ReportingRelationshipDirection direction = reciprocalDirection(entity.javaType(), targetType,
                    attribute.getName(), mappedBy, metamodel);
            boolean optional = attribute instanceof SingularAttribute<?, ?> singularAttribute
                    && singularAttribute.isOptional();
            relationships.add(new ReportingRelationshipMetadata(entity.entityName(), targetEntity.get(),
                    attribute.getName(), cardinality(entity.javaType(), attribute), direction, optional,
                    joinInformation(entity.javaType(), attribute.getName(), mappedBy)));
        }
        return List.copyOf(relationships);
    }

    private ReportingRelationshipDirection reciprocalDirection(Class<?> sourceType, Class<?> targetType,
            String attributeName, String mappedBy, Metamodel metamodel) {
        if (mappedBy != null && !mappedBy.isBlank()) {
            return ReportingRelationshipDirection.INBOUND;
        }
        try {
            ManagedType<?> target = metamodel.managedType(targetType);
            for (Attribute<?, ?> attribute : target.getAttributes()) {
                if (attributeType(attribute) == ReportingAttributeType.ASSOCIATION
                        && targetType(attribute).isAssignableFrom(sourceType)) {
                    return ReportingRelationshipDirection.BIDIRECTIONAL;
                }
            }
        } catch (RuntimeException ignored) {
            // Keep the relationship outbound when target metadata is unavailable.
        }
        return ReportingRelationshipDirection.OUTBOUND;
    }

    private ReportingCardinality cardinality(Class<?> sourceType, Attribute<?, ?> attribute) {
        if (attribute instanceof PluralAttribute<?, ?, ?> pluralAttribute) {
            if (hasAnnotation(sourceType, attribute.getName(), ManyToMany.class)) {
                return ReportingCardinality.MANY_TO_MANY;
            }
            if (hasAnnotation(sourceType, attribute.getName(), OneToMany.class)) {
                return ReportingCardinality.ONE_TO_MANY;
            }
            return ReportingCardinality.ONE_TO_MANY;
        }
        if (hasAnnotation(sourceType, attribute.getName(), ManyToOne.class)) {
            return ReportingCardinality.MANY_TO_ONE;
        }
        if (hasAnnotation(sourceType, attribute.getName(), OneToOne.class)) {
            return ReportingCardinality.ONE_TO_ONE;
        }
        if (hasAnnotation(sourceType, attribute.getName(), ManyToMany.class)) {
            return ReportingCardinality.MANY_TO_MANY;
        }
        return ReportingCardinality.ONE_TO_ONE;
    }

    private boolean hasAnnotation(Class<?> type, String attributeName,
            Class<? extends java.lang.annotation.Annotation> annotation) {
        Field field = findField(type, attributeName);
        if (field != null && field.isAnnotationPresent(annotation)) {
            return true;
        }
        Method getter = findGetter(type, attributeName);
        return getter != null && getter.isAnnotationPresent(annotation);
    }

    private Field findField(Class<?> type, String name) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try {
                return current.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                // Search inherited fields.
            }
        }
        return null;
    }

    private Method findGetter(Class<?> type, String name) {
        String getterName = "get" + Character.toUpperCase(name.charAt(0)) + name.substring(1);
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try {
                return current.getDeclaredMethod(getterName);
            } catch (NoSuchMethodException ignored) {
                // Try boolean-style getters below.
            }
        }
        return null;
    }

    private String mappedBy(Class<?> type, String attributeName) {
        Field field = findField(type, attributeName);
        if (field != null) {
            String mappedBy = mappedBy(field.getAnnotation(OneToOne.class), field.getAnnotation(OneToMany.class),
                    field.getAnnotation(ManyToMany.class));
            if (!mappedBy.isBlank()) {
                return mappedBy;
            }
        }
        Method getter = findGetter(type, attributeName);
        if (getter != null) {
            String mappedBy = mappedBy(getter.getAnnotation(OneToOne.class), getter.getAnnotation(OneToMany.class),
                    getter.getAnnotation(ManyToMany.class));
            if (!mappedBy.isBlank()) {
                return mappedBy;
            }
        }
        return null;
    }

    private String mappedBy(OneToOne oneToOne, OneToMany oneToMany, ManyToMany manyToMany) {
        if (oneToOne != null) {
            return oneToOne.mappedBy();
        }
        if (oneToMany != null) {
            return oneToMany.mappedBy();
        }
        if (manyToMany != null) {
            return manyToMany.mappedBy();
        }
        return "";
    }

    private String joinInformation(Class<?> type, String attributeName, String mappedBy) {
        if (mappedBy != null && !mappedBy.isBlank()) {
            return "mappedBy=" + mappedBy;
        }
        Field field = findField(type, attributeName);
        if (field != null) {
            jakarta.persistence.JoinColumn joinColumn = field.getAnnotation(jakarta.persistence.JoinColumn.class);
            if (joinColumn != null) {
                return "joinColumn=" + joinColumn.name();
            }
        }
        return "association=" + attributeName;
    }

    private Class<?> targetType(Attribute<?, ?> attribute) {
        if (attribute instanceof PluralAttribute<?, ?, ?> pluralAttribute) {
            return pluralAttribute.getElementType().getJavaType();
        }
        return attribute.getJavaType();
    }

    private Optional<String> entityNameForType(Class<?> type, Metamodel metamodel) {
        for (jakarta.persistence.metamodel.EntityType<?> entity : metamodel.getEntities()) {
            if (entity.getJavaType().equals(type)) {
                return Optional.of(entityName(entity));
            }
        }
        return Optional.empty();
    }

    private String entityName(jakarta.persistence.metamodel.EntityType<?> entity) {
        return entity.getName() != null && !entity.getName().isBlank() ? entity.getName()
                : entity.getJavaType().getSimpleName();
    }

    private String primaryKey(IdentifiableType<?> identifiableType) {
        try {
            if (identifiableType.hasSingleIdAttribute()) {
                return identifiableType.getId(identifiableType.getIdType().getJavaType()).getName();
            }
        } catch (RuntimeException ignored) {
            for (Attribute<?, ?> attribute : identifiableType.getAttributes()) {
                if (attribute instanceof SingularAttribute<?, ?> singularAttribute && singularAttribute.isId()) {
                    return attribute.getName();
                }
            }
        }
        return null;
    }

    private boolean isSensitiveAttribute(Attribute<?, ?> attribute) {
        String normalized = attribute.getName().toLowerCase(Locale.ROOT).replace("_", "").replace("-", "");
        return SENSITIVE_FIELD_NAMES.stream().anyMatch(normalized::contains)
                || Collection.class.isAssignableFrom(attribute.getJavaType()) && normalized.contains("photo");
    }

    private boolean isReportableBasicType(Class<?> type) {
        return type != null && !byte[].class.equals(type) && !java.sql.Blob.class.isAssignableFrom(type)
                && !java.sql.Clob.class.isAssignableFrom(type) && !java.nio.ByteBuffer.class.isAssignableFrom(type);
    }

    private boolean reportingEligible(Class<?> type) {
        String name = type.getName().toLowerCase(Locale.ROOT);
        return !name.contains(".internal.") && !name.contains(".audit.") && !name.contains("authentication");
    }
}
