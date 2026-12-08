-- Types de fichiers a joindre d'un reglement (FEATURE-imp2-impression-reglements.md R4 fiche) : table OMRAN,
-- colonnes relevees sur yesRemsProd ; idempotent, sans FK (lecture seule cote Arpent).
IF OBJECT_ID(N'dbo.StlSettlementDocumentToAttach', 'U') IS NULL
CREATE TABLE dbo.StlSettlementDocumentToAttach (
    PKey uniqueidentifier NOT NULL CONSTRAINT StlSettlementDocumentToAttach_PK PRIMARY KEY,
    StlSettlementId uniqueidentifier NULL,
    AdmAttachedFileTypeId uniqueidentifier NULL,
    UserCreate nvarchar(255) NULL,
    UserCreateDateTime datetime NULL,
    UserUpdate nvarchar(255) NULL,
    UserUpdateDateTime datetime NULL);
GO
