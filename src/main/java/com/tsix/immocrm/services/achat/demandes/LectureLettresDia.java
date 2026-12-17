package com.tsix.immocrm.services.achat.demandes;

import com.tsix.immocrm.services.achat.demandes.ImpressionDia.Destinataire;
import com.tsix.immocrm.services.achat.demandes.ImpressionDia.Lettres;
import com.tsix.immocrm.services.achat.demandes.ImpressionDia.Personne;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static com.tsix.immocrm.services.projet.travaux.ValeursNatives.moment;
import static com.tsix.immocrm.services.projet.travaux.ValeursNatives.uuid;

/** Données des LETTRES DE CONSULTATION d'une DIA (FEATURE-imp5c-impression-dia.md « LETTRES DE CONSULTATION »). */
@Component
class LectureLettresDia {

    // Société du projet (CfgCompanyView absente de la CI : tables lues), sinon celle de la DIA.
    private static final String SOCIETE = """
            SELECT co.Description, co.Address, co.Address2, co.Address3, co.ZipCode, co.City, pays.Description, co.Phone, co.Fax,
                tdg.Description, dg.Description, trt.Description, rt.Description, rt.EMail,
                bs.WithdrawalTenderDocumentsDate, bs.TenderMaturityDate, bs.PrjProjectId
            FROM BuySelection bs
            LEFT JOIN PrjProject p ON p.PKey = bs.PrjProjectId
            LEFT JOIN CfgCompany co ON co.PKey = COALESCE(p.CfgCompanyId, bs.CfgCompanyId)
            LEFT JOIN AdmCountry pays ON pays.PKey = co.AdmCountryId
            LEFT JOIN CfgTier dg ON dg.PKey = co.CfgTierId
            LEFT JOIN AdmTierTitle tdg ON tdg.PKey = dg.AdmTierTitleId
            LEFT JOIN CfgTier rt ON rt.PKey = co.CfgTechnicalManagerId
            LEFT JOIN AdmTierTitle trt ON trt.PKey = rt.AdmTierTitleId
            WHERE bs.PKey = :id""";
    private static final String DESTINATAIRES = """
            SELECT t.Description, t.Fax, t.EMail, tc.Description, ct.Description
            FROM BuySelectionSupplier s
            JOIN CfgTier t ON t.PKey = s.CfgTierId
            LEFT JOIN CfgTier ct ON ct.PKey = t.CfgContactId
            LEFT JOIN AdmTierTitle tc ON tc.PKey = ct.AdmTierTitleId
            WHERE s.BuySelectionId = :id ORDER BY t.Description, s.PKey""";
    private static final String CHAMPS_PRESENTS = "SELECT CASE WHEN OBJECT_ID('dbo.AdmSpecificField','U') IS NULL"
            + " OR OBJECT_ID('dbo.AdmSpecificFieldValue','U') IS NULL THEN 0 ELSE 1 END";
    private static final String CHAMPS = "SELECT f.Name, v.Value FROM AdmSpecificFieldValue v"
            + " JOIN AdmSpecificField f ON f.PKey = v.AdmSpecificFieldId WHERE v.NameSpaceId = :objet AND v.Value IS NOT NULL";

    private final EntityManager em;

    LectureLettresDia(EntityManager em) {
        this.em = em;
    }

    Lettres lire(UUID dia) {
        Object[] s = (Object[]) em.createNativeQuery(SOCIETE).setParameter("id", dia).getSingleResult();
        UUID projet = uuid(s[16]);
        return new Lettres(chaine(s[0]), adresse(s), chaine(s[7]), chaine(s[8]), new Personne(chaine(s[9]), chaine(s[10])),
                new Personne(chaine(s[11]), chaine(s[12])), chaine(s[13]), moment(s[14]), moment(s[15]), destinataires(dia),
                champs(projet), champs(dia));
    }

    private List<Destinataire> destinataires(UUID dia) {
        List<?> lignes = em.createNativeQuery(DESTINATAIRES).setParameter("id", dia).getResultList();
        return lignes.stream()
                .map(o -> (Object[]) o)
                .map(r -> new Destinataire(chaine(r[0]), chaine(r[1]), chaine(r[2]), new Personne(chaine(r[3]), chaine(r[4]))))
                .toList();
    }

    /** Champs spécifiques (Name → Value) de l'objet ; vides si les tables manquent (CI) ou sans objet. */
    private Map<String, String> champs(UUID objet) {
        if (objet == null || ((Number) em.createNativeQuery(CHAMPS_PRESENTS).getSingleResult()).intValue() == 0) {
            return Map.of();
        }
        Map<String, String> valeurs = new HashMap<>();
        for (Object ligne : em.createNativeQuery(CHAMPS).setParameter("objet", objet).getResultList()) {
            Object[] r = (Object[]) ligne;
            valeurs.putIfAbsent(chaine(r[0]), chaine(r[1]));
        }
        return valeurs;
    }

    /** Adresse, adresse 2 et 3, code postal, ville, pays séparés par une espace (MainAddress1 de CfgCompanyView). */
    private static String adresse(Object[] s) {
        return IntStream.rangeClosed(1, 6).mapToObj(i -> chaine(s[i]).strip()).filter(t -> !t.isEmpty())
                .collect(Collectors.joining(" "));
    }

    private static String chaine(Object brut) {
        return Objects.toString(brut, "");
    }
}
