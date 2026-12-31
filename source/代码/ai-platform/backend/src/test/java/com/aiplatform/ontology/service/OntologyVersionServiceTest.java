package com.aiplatform.ontology.service;

import com.aiplatform.common.BizException;
import com.aiplatform.ontology.entity.*;
import com.aiplatform.ontology.mapper.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OntologyVersionServiceTest {
    private final OntologyVersionMapper versions = mock(OntologyVersionMapper.class);
    private final DomainMapper domains = mock(DomainMapper.class);
    private final ObjectTypeMapper objects = mock(ObjectTypeMapper.class);
    private final RelationTypeMapper relations = mock(RelationTypeMapper.class);
    private final OntologyVersionService service = new OntologyVersionService(versions, domains, objects, relations,
            new ObjectMapper(), mock(DefinitionGuard.class), mock(GraphStore.class));

    @Test void preMigrationSnapshotStillOpens() {
        String json = """
                {"types":[{"code":"CONTRACT","name":"合同"}],"relations":[]}
                """;
        assertTrue(service.parseSnapshot(json).types.get(0).properties.isEmpty());
        assertNull(service.parseSnapshot("{}"));
    }

    @Test void snapshotFreezesPropertiesAndDiffDetectsChanges() {
        ObjectType type = draftObject();
        var p = DefinitionGuardTest.property("amount", "DECIMAL", false);
        type.setProperties(List.of(p));
        String json = service.draftSnapshotJson(1L);
        type.setProperties(List.of(DefinitionGuardTest.property("amount", "DECIMAL", true)));
        var frozen = service.parseSnapshot(json).types.get(0).properties;
        assertEquals(List.of(p), frozen);
        var diff = OntologyChangeService.propertyDiff(frozen, type.getProperties());
        assertEquals("属性 amount", diff.get(0).get("field"));
        assertTrue(diff.get(0).get("after").toString().contains("必填"));
        assertTrue(OntologyChangeService.propertyDiff(frozen, frozen).isEmpty());
        assertEquals(1, OntologyChangeService.propertyDiff(frozen, List.of()).size());
    }

    @Test void rollbackUpdatesDraftInPlace() {
        ObjectType type = draftObject();
        String json = service.draftSnapshotJson(1L);
        type.setName("改名后");
        version(json, 1);
        service.rollback(3L, 2L);
        assertEquals("采购合同", type.getName());
        assertEquals(8L, type.getId());
        verify(objects).update(type);
        verify(objects, never()).deleteByDomain(anyLong());
        verify(relations, never()).deleteByDomain(anyLong());
    }

    @Test void rollbackRejectsIncompleteSnapshot() {
        version("""
                {"types":[],"relations":[]}
                """, 1);
        assertThrows(BizException.class, () -> service.rollback(3L, 2L));
        verifyNoInteractions(objects, relations);
    }

    private ObjectType draftObject() {
        ObjectType type = new ObjectType();
        type.setId(8L);
        type.setCode("CONTRACT");
        type.setName("采购合同");
        type.setDomainId(1L);
        type.setVersionId(0L);
        type.setColor("#4E7FFF");
        when(objects.listByDomain(1L)).thenReturn(List.of(type));
        return type;
    }

    private void version(String json, int count) {
        OntologyVersion v = new OntologyVersion();
        v.setDomainId(1L);
        v.setSnapshotJson(json);
        v.setTypeCount(count);
        v.setRelationCount(0);
        when(versions.get(3L)).thenReturn(v);
    }
}
