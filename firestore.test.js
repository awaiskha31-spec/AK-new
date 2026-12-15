const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const WORKSPACE_ID = "ak_motors_main";
const OWNER_UID = "owner_awais_uid";
const OWNER_EMAIL = "awaiskha31@gmail.com";
const STAFF_UID_1 = "staff_phone_2_uid";
const STAFF_EMAIL_1 = "mechanic.akmotors@gmail.com";
const INTRUDER_UID = "intruder_bob_uid";
const INTRUDER_EMAIL = "bob.intruder@gmail.com";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function nowPast(offsetMs = 2000) {
  return new Date(Date.now() - offsetMs);
}

function futureDate() {
  return new Date(Date.now() + 120000);
}

function ownerCtx() {
  return testEnv.authenticatedContext(OWNER_UID, {
    email: OWNER_EMAIL,
    email_verified: true,
  });
}

function staffCtx(uid = STAFF_UID_1, email = STAFF_EMAIL_1, verified = true) {
  return testEnv.authenticatedContext(uid, {
    email,
    email_verified: verified,
  });
}

function intruderCtx(verified = true) {
  return testEnv.authenticatedContext(INTRUDER_UID, {
    email: INTRUDER_EMAIL,
    email_verified: verified,
  });
}

async function seedWorkspaceAndInvite(withStaffInvite = false) {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    const past = nowPast(15000);
    await db.doc(`workspaces/${WORKSPACE_ID}`).set({
      name: "AK MOTORS AMRAVATI",
      ownerUid: OWNER_UID,
      ownerEmail: OWNER_EMAIL,
      maxDevices: 10,
      initialized: true,
      createdAt: past,
      updatedAt: past,
    });
    if (withStaffInvite) {
      await db.doc(`workspaces/${WORKSPACE_ID}/invites/${STAFF_EMAIL_1}`).set({
        email: STAFF_EMAIL_1,
        displayName: "Workshop Floor Staff",
        role: "STAFF",
        invitedByUid: OWNER_UID,
        active: true,
        createdAt: past,
        updatedAt: past,
      });
    }
  });
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated requests are denied across workspace and all subcollections", async () => {
  await seedWorkspaceAndInvite(true);
  const unauthDb = testEnv.unauthenticatedContext().firestore();

  await assertFails(unauthDb.collection("workspaces").get());
  await assertFails(unauthDb.doc(`workspaces/${WORKSPACE_ID}`).get());
  await assertFails(unauthDb.collection(`workspaces/${WORKSPACE_ID}/vehicles`).get());
  await assertFails(unauthDb.collection(`workspaces/${WORKSPACE_ID}/estimates`).get());
  await assertFails(
    unauthDb.doc(`workspaces/${WORKSPACE_ID}/vehicles/AKM-V001`).set({
      registrationNumber: "MH27AB1234",
      make: "Tata",
      model: "Nexon",
      archived: false,
      clientCreatedAt: 1000,
      clientUpdatedAt: 1000,
      updatedByDeviceId: "dev1",
      updatedByUid: "anon",
      createdAt: nowPast(),
      updatedAt: nowPast(),
    })
  );
});

test("Non-member intruder cannot read, list, write, or self-invite", async () => {
  await seedWorkspaceAndInvite(true);
  const bobDb = intruderCtx(true).firestore();

  await assertFails(bobDb.collection("workspaces").get());
  await assertFails(bobDb.doc(`workspaces/${WORKSPACE_ID}`).get());
  await assertFails(bobDb.collection(`workspaces/${WORKSPACE_ID}/vehicles`).get());
  await assertFails(bobDb.collection(`workspaces/${WORKSPACE_ID}/expenses`).get());
  await assertFails(bobDb.collection(`workspaces/${WORKSPACE_ID}/devices`).get());
  await assertFails(
    bobDb.doc(`workspaces/${WORKSPACE_ID}/invites/${INTRUDER_EMAIL}`).set({
      email: INTRUDER_EMAIL,
      displayName: "Fake Admin",
      role: "ADMIN",
      invitedByUid: INTRUDER_UID,
      active: true,
      createdAt: nowPast(),
      updatedAt: nowPast(),
    })
  );
  await assertFails(
    bobDb.doc(`workspaces/${WORKSPACE_ID}/members/${INTRUDER_UID}`).set({
      uid: INTRUDER_UID,
      email: INTRUDER_EMAIL,
      displayName: "Fake Member",
      role: "ADMIN",
      active: true,
      createdAt: nowPast(),
      updatedAt: nowPast(),
    })
  );
});

test("Unverified email cannot claim invited team account access", async () => {
  await seedWorkspaceAndInvite(true);
  const unverifiedStaffDb = staffCtx(INTRUDER_UID, STAFF_EMAIL_1, false).firestore();
  await assertFails(unverifiedStaffDb.collection(`workspaces/${WORKSPACE_ID}/vehicles`).get());
});

test("Owner bootstraps workspace, manages 5 devices, creates/updates vehicles, and rejects tampered payloads", async () => {
  const ownerDb = ownerCtx().firestore();
  const t0 = nowPast(8000);

  await assertSucceeds(
    ownerDb.doc(`workspaces/${WORKSPACE_ID}`).set({
      name: "AK MOTORS AMRAVATI",
      ownerUid: OWNER_UID,
      ownerEmail: OWNER_EMAIL,
      maxDevices: 10,
      initialized: true,
      createdAt: t0,
      updatedAt: t0,
    })
  );

  // Register 5 devices simultaneously on the same AK Motors business account
  for (let i = 1; i <= 5; i++) {
    await assertSucceeds(
      ownerDb.doc(`workspaces/${WORKSPACE_ID}/devices/phone_${i}`).set({
        deviceId: `phone_${i}`,
        deviceName: `Samsung Galaxy Phone ${i}`,
        ownerUid: OWNER_UID,
        email: OWNER_EMAIL,
        appVersion: "7.0",
        authorized: true,
        platform: "android",
        lastSeenAt: nowPast(2000),
        createdAt: t0,
        updatedAt: nowPast(2000),
      })
    );
  }

  // Create vehicle using exact Kotlin Sync payload
  await assertSucceeds(
    ownerDb.doc(`workspaces/${WORKSPACE_ID}/vehicles/AKM-V001`).set({
      registrationNumber: "MH27AB1234",
      make: "Tata",
      model: "Nexon",
      variant: "XZ+",
      manufacturingYear: 2023,
      registrationYear: 2023,
      fuelType: "Diesel",
      transmission: "Manual",
      ownership: "1st Owner",
      engineNumber: "ENG123",
      chassisNumber: "MAT123",
      rcAvailable: true,
      purchaseDate: "15 Oct 2026",
      purchaseAmount: 450000,
      sellerName: "Anand",
      sellerMobile: "9822119988",
      vehicleLocation: "Amravati Yard",
      vehicleCondition: "Accidental",
      arrivalDate: "16 Oct 2026",
      expectedDeliveryDate: "25 Nov 2026",
      repairStatus: "Parts Pending",
      notes: "Front damage",
      mainPhotoUri: "",
      archived: false,
      clientCreatedAt: 1730000000000,
      clientUpdatedAt: 1730000000000,
      updatedByDeviceId: "phone_1",
      updatedByUid: OWNER_UID,
      createdAt: t0,
      updatedAt: t0,
    })
  );

  // Partial update preserving createdAt
  await assertSucceeds(
    ownerDb.doc(`workspaces/${WORKSPACE_ID}/vehicles/AKM-V001`).update({
      repairStatus: "Repair Completed",
      clientUpdatedAt: 1730000099000,
      updatedByDeviceId: "phone_2",
      updatedByUid: OWNER_UID,
      updatedAt: nowPast(1000),
    })
  );

  // Reject mutating createdAt
  await assertFails(
    ownerDb.doc(`workspaces/${WORKSPACE_ID}/vehicles/AKM-V001`).update({
      createdAt: nowPast(500),
      updatedAt: nowPast(500),
    })
  );

  // Reject unexpected extra key ("id")
  await assertFails(
    ownerDb.doc(`workspaces/${WORKSPACE_ID}/vehicles/AKM-V002`).set({
      id: "AKM-V002",
      registrationNumber: "MH27CD9999",
      make: "Maruti",
      model: "Swift",
      archived: false,
      clientCreatedAt: 1730000000000,
      clientUpdatedAt: 1730000000000,
      updatedByDeviceId: "phone_1",
      updatedByUid: OWNER_UID,
      createdAt: t0,
      updatedAt: t0,
    })
  );

  // Reject future timestamp tampering
  await assertFails(
    ownerDb.doc(`workspaces/${WORKSPACE_ID}/vehicles/AKM-V003`).set({
      registrationNumber: "MH27EF1111",
      make: "Hyundai",
      model: "Creta",
      archived: false,
      clientCreatedAt: 1730000000000,
      clientUpdatedAt: 1730000000000,
      updatedByDeviceId: "phone_1",
      updatedByUid: OWNER_UID,
      createdAt: futureDate(),
      updatedAt: futureDate(),
    })
  );
});

test("Invited staff phone can join, read/write shared ERP data, but cannot escalate or hijack workspace", async () => {
  await seedWorkspaceAndInvite(true);
  const staffDb = staffCtx().firestore();
  const t0 = nowPast(5000);

  // Staff claims their own STAFF membership doc
  await assertSucceeds(
    staffDb.doc(`workspaces/${WORKSPACE_ID}/members/${STAFF_UID_1}`).set({
      uid: STAFF_UID_1,
      email: STAFF_EMAIL_1,
      displayName: "Mechanic Phone 2",
      role: "STAFF",
      active: true,
      createdAt: t0,
      updatedAt: t0,
    })
  );

  // Staff CANNOT claim ADMIN role
  await assertFails(
    staffDb.doc(`workspaces/${WORKSPACE_ID}/members/${STAFF_UID_1}_admin`).set({
      uid: `${STAFF_UID_1}_admin`,
      email: STAFF_EMAIL_1,
      displayName: "Fake Admin",
      role: "ADMIN",
      active: true,
      createdAt: t0,
      updatedAt: t0,
    })
  );

  // Staff can read & create requirement on shared workspace
  await assertSucceeds(staffDb.collection(`workspaces/${WORKSPACE_ID}/vehicles`).get());
  await assertSucceeds(
    staffDb.doc(`workspaces/${WORKSPACE_ID}/vehicle_part_requirements/1001`).set({
      vehicleId: "AKM-V001",
      registrationNumber: "MH27AB1234",
      makeAndModel: "Tata Nexon",
      estimateNumber: "AKM_EST_1",
      partName: "Front Bumper",
      oemNumber: "5424541001",
      requiredQuantity: 1,
      orderedQuantity: 1,
      receivedQuantity: 0,
      installedQuantity: 0,
      returnedQuantity: 0,
      purchasePrice: 3800,
      sellingPrice: 4900,
      preferredSupplier: "Amravati Auto Spares",
      priority: "VOR",
      status: "ORDERED",
      requirementDate: "12 Dec 2026",
      notes: "Urgent VOR",
      clientCreatedAt: 1730000000000,
      updatedByDeviceId: "staff_phone_2",
      updatedByUid: STAFF_UID_1,
      createdAt: t0,
      updatedAt: t0,
    })
  );

  // Staff CANNOT overwrite workspace root ownership or create invites
  await assertFails(
    staffDb.doc(`workspaces/${WORKSPACE_ID}`).update({
      ownerUid: STAFF_UID_1,
      updatedAt: nowPast(500),
    })
  );
  await assertFails(
    staffDb.doc(`workspaces/${WORKSPACE_ID}/invites/${INTRUDER_EMAIL}`).set({
      email: INTRUDER_EMAIL,
      displayName: "Sneaky Invite",
      role: "STAFF",
      invitedByUid: STAFF_UID_1,
      active: true,
      createdAt: t0,
      updatedAt: t0,
    })
  );
});

test("Multi-phone updates preserve createdAt and owner can revoke staff devices", async () => {
  await seedWorkspaceAndInvite(true);
  const ownerDb = ownerCtx().firestore();
  const staffDb = staffCtx().firestore();
  const t0 = nowPast(10000);

  // Staff joins members & registers device phone_2
  await assertSucceeds(
    staffDb.doc(`workspaces/${WORKSPACE_ID}/members/${STAFF_UID_1}`).set({
      uid: STAFF_UID_1,
      email: STAFF_EMAIL_1,
      displayName: "Phone 2 Desk",
      role: "STAFF",
      active: true,
      createdAt: t0,
      updatedAt: t0,
    })
  );
  await assertSucceeds(
    staffDb.doc(`workspaces/${WORKSPACE_ID}/devices/phone_2`).set({
      deviceId: "phone_2",
      deviceName: "Redmi Note Desk",
      ownerUid: STAFF_UID_1,
      email: STAFF_EMAIL_1,
      appVersion: "7.0",
      authorized: true,
      platform: "android",
      createdAt: t0,
      updatedAt: t0,
      lastSeenAt: t0,
    })
  );

  // Owner creates vehicle then updates it during full restore sync without overwriting createdAt
  await assertSucceeds(
    ownerDb.doc(`workspaces/${WORKSPACE_ID}/vehicles/AKM-V005`).set({
      registrationNumber: "MH27XY5555",
      make: "Hyundai",
      model: "i20",
      archived: false,
      clientCreatedAt: 1730000000000,
      clientUpdatedAt: 1730000000000,
      updatedByDeviceId: "phone_1",
      updatedByUid: OWNER_UID,
      createdAt: t0,
      updatedAt: t0,
    })
  );
  await assertSucceeds(
    ownerDb.doc(`workspaces/${WORKSPACE_ID}/vehicles/AKM-V005`).update({
      registrationNumber: "MH27XY5555",
      make: "Hyundai",
      model: "i20 Asta",
      archived: false,
      clientCreatedAt: 1730000000000,
      clientUpdatedAt: 1730000005000,
      updatedByDeviceId: "phone_1",
      updatedByUid: OWNER_UID,
      updatedAt: nowPast(1000),
    })
  );

  // Owner revokes phone_2 device access & disables staff membership
  await assertSucceeds(
    ownerDb.doc(`workspaces/${WORKSPACE_ID}/devices/phone_2`).update({
      authorized: false,
      updatedAt: nowPast(500),
    })
  );
  await assertSucceeds(
    ownerDb.doc(`workspaces/${WORKSPACE_ID}/members/${STAFF_UID_1}`).update({
      active: false,
      updatedAt: nowPast(400),
    })
  );

  // Once deactivated, staff can no longer read or write shared vehicles
  await assertFails(staffDb.collection(`workspaces/${WORKSPACE_ID}/vehicles`).get());
  await assertFails(
    staffDb.doc(`workspaces/${WORKSPACE_ID}/vehicles/AKM-V006`).set({
      registrationNumber: "MH27ZZ0000",
      make: "Tata",
      model: "Punch",
      archived: false,
      clientCreatedAt: 1730000000000,
      clientUpdatedAt: 1730000000000,
      updatedByDeviceId: "phone_2",
      updatedByUid: STAFF_UID_1,
      createdAt: nowPast(200),
      updatedAt: nowPast(200),
    })
  );
});
