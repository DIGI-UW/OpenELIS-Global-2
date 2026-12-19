package org.openelisglobal.microbiology.service;

import java.util.UUID;
import java.util.function.Consumer;
import org.openelisglobal.inventory.service.InventoryItemService;
import org.openelisglobal.inventory.valueholder.InventoryItem;
import org.openelisglobal.testreagentlink.service.TestReagentLinkService;
import org.openelisglobal.testreagentlink.valueholder.TestReagentLink;

final class TestReagents {
    private TestReagents() {
    }

    static InventoryItem getOrCreateItem(InventoryItemService items, String name, Consumer<InventoryItem> init) {
        InventoryItem item = items.getByExactName(name);
        if (item == null) {
            item = new InventoryItem();
            item.setFhirUuid(UUID.randomUUID());
            item.setName(name);
            init.accept(item);
            items.insert(item);
        }
        return item;
    }

    static TestReagentLink upsertLink(TestReagentLinkService links, String testId, Long reagentId,
            Consumer<TestReagentLink> fields) {
        TestReagentLink link = links.getByTestIdAndReagentId(testId, reagentId);
        if (link != null) {
            fields.accept(link);
            return links.update(link);
        }
        link = new TestReagentLink();
        link.setTestId(testId);
        link.setReagentId(reagentId);
        fields.accept(link);
        links.insert(link);
        return link;
    }
}
