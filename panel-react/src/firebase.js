// Satu titik pendaftaran Firebase untuk seluruh panel React.
import { getApp, getApps, initializeApp } from "firebase/app";
import { getAuth } from "firebase/auth";
import { getFirestore } from "firebase/firestore";
import { getDatabase } from "firebase/database";
import { getStorage } from "firebase/storage";

export const firebaseConfig = {
  apiKey: "AIzaSyDJaBQb0UyMOdKCpMsO_Hu7LTC3ZQ75p3k",
  authDomain: "viza-chat.firebaseapp.com",
  projectId: "viza-chat",
  storageBucket: "viza-chat.firebasestorage.app",
  messagingSenderId: "540466645864",
  databaseURL: "https://viza-chat-default-rtdb.asia-southeast1.firebasedatabase.app",
};

export const PEMILIK = "developerex100@gmail.com";
export const PEMILIK_LAMA = "bangexx01@gmail.com";
export function isPemilik(e) {
  const s = String(e || "").toLowerCase();
  return s === PEMILIK || s === PEMILIK_LAMA;
}
export const app = initializeApp(firebaseConfig);
// Data (Firestore & Realtime Database) memakai project viza-chat karena semua
// user, aset, dan pengaturan aplikasi baru ada di sana. Login admin panel tetap
// memakai project lama supaya akun pemilik tidak perlu dibuat ulang.
// Aplikasi Firebase KEDUA: project baru Viza (viza-chat) dengan paket
// com.vizachat.app. Panel utama masih memakai project lama my-app-e7f8c,
// sedangkan alat "Ganti ID" harus menulis ke project yang dipakai aplikasi
// baru, jadi dipisah supaya data panel lain tidak ikut pindah.
export const firebaseConfigViza = {
  apiKey: "AIzaSyDJaBQb0UyMOdKCpMsO_Hu7LTC3ZQ75p3k",
  authDomain: "viza-chat.firebaseapp.com",
  projectId: "viza-chat",
  storageBucket: "viza-chat.firebasestorage.app",
  messagingSenderId: "540466645864",
  appId: "1:540466645864:android:43847608b4ebfebfa8e4dd",
  databaseURL: "https://viza-chat-default-rtdb.asia-southeast1.firebasedatabase.app",
};
export const appViza = getApps().some((a) => a.name === "viza")
  ? getApp("viza")
  : initializeApp(firebaseConfigViza, "viza");
export const dbViza = getFirestore(appViza);
export const rtdbViza = getDatabase(appViza);

// Login panel memakai auth project viza-chat (didefinisikan setelah appViza).
export const auth = getAuth(appViza);

export const db = getFirestore(appViza);
export const rtdb = getDatabase(appViza);
export const storage = getStorage(app);

// Aplikasi Firebase kedua: dipakai membuat akun admin baru tanpa mengeluarkan
// akun pemilik yang sedang masuk. createUserWithEmailAndPassword pada auth
// utama akan otomatis berpindah ke akun baru, sedangkan di sini tidak.
export const appKedua = getApps().some((a) => a.name === "kedua")
  ? getApp("kedua")
  : initializeApp(firebaseConfig, "kedua");
export const authKedua = getAuth(app);
