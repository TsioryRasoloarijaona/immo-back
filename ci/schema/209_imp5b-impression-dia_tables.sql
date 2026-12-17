-- Lot imp5b (FEATURE-imp5b-impression-dia.md) : liens état ↔ entité / statut de workflow, définitions de yesRemsProd.
IF OBJECT_ID('dbo.StrReport', 'U') IS NULL
    CREATE TABLE dbo.StrReport (
        PKey uniqueidentifier NOT NULL CONSTRAINT StrReport_PK PRIMARY KEY,
        AdmReportId uniqueidentifier NULL,
        Code nvarchar(255) NULL,
        Description nvarchar(255) NULL,
        StrConfigEntityId uniqueidentifier NULL);

IF OBJECT_ID('dbo.StrStatusReport', 'U') IS NULL
    CREATE TABLE dbo.StrStatusReport (
        PKey uniqueidentifier NOT NULL CONSTRAINT StrStatusReport_PK PRIMARY KEY,
        StrReportId uniqueidentifier NULL,
        StrStatusId uniqueidentifier NULL);
