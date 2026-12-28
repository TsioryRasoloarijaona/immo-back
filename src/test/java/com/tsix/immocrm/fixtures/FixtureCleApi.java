package com.tsix.immocrm.fixtures;

import com.tsix.immocrm.domain.PorteeCleApi;
import com.tsix.immocrm.entities.adm.AdmUser;
import com.tsix.immocrm.entities.app.AppApiClient;
import com.tsix.immocrm.repositories.app.AppApiClientRepository;
import com.tsix.immocrm.security.CleApiService;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.UUID;

/** Clés d'API actives ; portées passées par leur code, un code inconnu étant ignoré à la lecture de la colonne. */
@Component
public class FixtureCleApi {

    private final AppApiClientRepository clients;
    private final CleApiService cles;

    public FixtureCleApi(AppApiClientRepository clients, CleApiService cles) {
        this.clients = clients;
        this.cles = cles;
    }

    /** Valeur en clair de la clé, à poser dans l'en-tête. */
    public String cle(AdmUser compte, String... portees) {
        String cle = cles.genererCle();
        AppApiClient client = new AppApiClient();
        client.setId(UUID.randomUUID());
        client.setNom("cle-" + UUID.randomUUID());
        client.setCleHash(CleApiService.hacher(cle));
        client.setClePrefixe(CleApiService.prefixeAffiche(cle));
        client.setAdmUser(compte);
        client.setPortees(String.join(",", portees));
        client.setActif(true);
        client.setUserCreateDateTime(LocalDateTime.now());
        clients.save(client);
        return cle;
    }

    /** Clé portant toutes les portées de l'énumération, présentes et à venir. */
    public String cleToutesPortees(AdmUser compte) {
        return cle(compte, PorteeCleApi.versColonne(EnumSet.allOf(PorteeCleApi.class)));
    }
}
