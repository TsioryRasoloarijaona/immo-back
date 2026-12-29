package com.tsix.immocrm.controller.projet;

import com.tsix.immocrm.config.CollecteurLignesEcrites;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.event.service.spi.EventListenerRegistry;
import org.hibernate.event.spi.EventType;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationEventPublisher;

/** Le collecteur de la remontée n'est branché qu'en deux bases : à importer pour l'observer en mono-base. */
@TestConfiguration
class CollecteurBranche {

    CollecteurBranche(EntityManagerFactory fabrique, ApplicationEventPublisher publication) {
        CollecteurLignesEcrites collecteur = new CollecteurLignesEcrites(publication);
        EventListenerRegistry registre = fabrique.unwrap(SessionFactoryImplementor.class).getEventListenerRegistry();
        registre.appendListeners(EventType.POST_INSERT, collecteur);
        registre.appendListeners(EventType.POST_UPDATE, collecteur);
        registre.appendListeners(EventType.POST_DELETE, collecteur);
    }
}
