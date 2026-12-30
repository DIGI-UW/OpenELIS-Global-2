package org.openelisglobal.containertype.dao;

import java.util.Optional;
import org.openelisglobal.common.dao.BaseDAO;
import org.openelisglobal.containertype.valueholder.ContainerType;

public interface ContainerTypeDAO extends BaseDAO<ContainerType, Long> {

    Optional<ContainerType> findByCode(String code);

    /**
     * How many samples were taken in this container (FR-G3): those that record it
     * by id, as clinical order entry does, and those that name it only in words, as
     * older samples, the environmental order form and the culture set do. The words
     * are the container's name or, for one linked to an entry of the Sample
     * Container list ({@link #isSampleContainerEntryCode}), the entry's own words,
     * which renaming the container does not change.
     */
    int countSamplesUsing(ContainerType type);

    /**
     * Adds an Environmental container type for each entry of the environmental
     * container dictionary that has none yet (FR-G4), and the Environmental domain
     * to each container linked to an entry; returns how many it added.
     */
    int importEnvironmentalDictionary();

    /**
     * Whether this is the code the import gives an entry of the Sample Container
     * list (ENV-&lt;entry id&gt;): the link from a container to its entry. A code
     * typed in that shape for an id that is not such an entry links nothing.
     */
    boolean isSampleContainerEntryCode(String code);
}
