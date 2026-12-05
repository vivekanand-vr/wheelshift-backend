## Summary of changes in Entities

| Entity | Single Image | Gallery/Multiple Images | Documents | Report/Attachments | Status |
| --- | --- | --- | --- | --- | --- |
| **CarModel** | ✅ modelImageId | - | - | - | ✅ **UPDATED** (Entity + DTOs + Mapper) |
| **MotorcycleModel** | ✅ modelImageId | - | - | - | ✅ **UPDATED** (Entity + DTOs + Mapper) |
| **Car** | ✅ primaryImageId | ✅ galleryImageIds | ✅ documentFileIds | - | ✅ **UPDATED** (Entity + DTOs + Mapper) |
| **Motorcycle** | ✅ primaryImageId | ✅ galleryImageIds | ✅ documentFileIds | - | ✅ **UPDATED** (Entity + DTOs + Mapper) |
| **CarInspection** | - | ✅ inspectionImageIds | - | ✅ inspectionReportFileId | ✅ **COMPLETE** (Full Stack: Entity + DTOs + Mapper + Service + Controller) |
| **MotorcycleInspection** | - | ✅ inspectionImageIds | - | ✅ inspectionReportFileId | ✅ **COMPLETE** (Full Stack: Entity + DTOs + Mapper + Service + Controller) |
| **Employee** | ✅ profileImageId | - | - | - | ✅ **UPDATED** (Entity + DTOs + Mapper) |
| **Client** | ✅ profileImageId | - | ✅ documentFileIds | - | ✅ **UPDATED** (Entity + DTOs + Mapper) |
| **StorageLocation** | ✅ locationImageId | - | - | - | ✅ **UPDATED** (Entity + DTOs + Mapper) |
| **Sale** | - | - | ✅ saleDocumentIds | - | ✅ **UPDATED** (Entity + DTOs + Mapper) |
| **FinancialTransaction** | - | - | ✅ transactionFileIds | - | ✅ **UPDATED** (Entity + DTOs + Mapper) |
| **Event** | - | - | - | ✅ attachmentFileIds | ✅ **UPDATED** (Entity + DTOs + Mapper) |
| **Inquiry** | - | - | - | ✅ attachmentFileIds | ✅ **UPDATED** (Entity + DTOs + Mapper) |
| **Reservation** | - | - | ✅ reservationDocumentIds | - | ✅ **UPDATED** (Entity + DTOs + Mapper) |
| **Task** | - | - | - | ✅ attachmentFileIds | ✅ **UPDATED** (Entity + DTOs + Mapper) |

## 🎉 File Handling Integration Complete!

**Status:** ✅ ALL 15 ENTITIES COMPLETED (100%)

All entities in the WheelShift Pro application now have complete file handling support with:
- File IDs stored in database (VARCHAR or TEXT columns; multi-value columns are comma-joined internally)
- Automatic URL generation via `FileUrlBuilder` — every `*Url` field is a **signed, expiring** link
  (`/api/v1/files/public/{fileId}?exp=…&sig=…`, HMAC-SHA256 via `FileUrlSigner`, valid ≥ 2 h) that works
  without a JWT, e.g. directly in `<img src>`
- Request DTOs accept file IDs as input — multi-value fields are ID arrays (`List<String>`, e.g. `galleryImageIds: ["…"]`)
- Response DTOs return both file IDs (`List<String>` for multi-value fields, never comma-joined strings) and signed URLs
- MapStruct mappers handle conversion between the stored comma-joined strings and Lists (`FileUrlBuilder.joinList` / `toIdList`)
- Clients store IDs, never URLs; an expired/tampered link returns 403 `INVALID_FILE_SIGNATURE`
- Full support for both Car and Motorcycle entities where applicable

**Key Benefits:**
- Cloud-ready architecture (easy migration to S3/Azure Blob)
- No foreign key constraints on file references
- Flexible file management without database schema changes
- Centralized (signed) URL generation logic — see [README](./README.md#signed-file-urls)
- Type-safe file handling with proper validation