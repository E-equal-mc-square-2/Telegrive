import { setGlobalOptions } from "firebase-functions/v2";

setGlobalOptions({
  region: "asia-southeast1",
  maxInstances: 10,
});

export { bootstrapOwner, verifyOwnerAccess, refreshOwnerClaims } from "./authFunctions";
export {
  createReleaseDraft,
  finalizeReleaseUpload,
  publishRelease,
  disableRelease,
  setLatestRelease,
  getUpdateInfo,
  createDownloadTicket,
} from "./releaseFunctions";
export {
  telegramWebhook,
  processTelegramApk,
  processReleaseJob,
  checkTelegramConnection,
} from "./telegramFunctions";
export {
  generateLicenseKeys,
  activateLicense,
  validateLicense,
  revokeLicense,
  extendLicense,
  renewLicense,
  resetLicenseBinding,
  getLicenseDetails,
  listCustomers,
  getCustomerDetails,
  updatePaymentStatus,
} from "./licenseFunctions";
export {
  getDashboardStats,
  getSystemHealth,
  getAuditLogs,
  updateAppConfig,
} from "./adminFunctions";
