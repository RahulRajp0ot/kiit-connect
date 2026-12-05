import { Injectable } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { ApiService } from './api.service';

@Injectable({ providedIn: 'root' })
export class PushNotificationService {
  supported = false;
  permission: NotificationPermission = 'default';
  subscribed = false;
  loading = false;

  constructor(private api: ApiService) {
    if (typeof window !== 'undefined' && typeof navigator !== 'undefined') {
      this.supported = 'serviceWorker' in navigator && 'PushManager' in window && 'Notification' in window;
      if (this.supported) {
        this.permission = Notification.permission;
      }
    }
  }

  async initIfGranted(): Promise<void> {
    if (!this.supported || Notification.permission !== 'granted') return;
    try {
      await this.syncSubscription();
    } catch {
      // Non-fatal if push registration is unavailable in environment
    }
  }

  async enableNotifications(): Promise<{ ok: boolean; message: string }> {
    if (!this.supported) {
      return { ok: false, message: 'Browser notifications are not supported on this browser.' };
    }

    this.loading = true;
    try {
      const perm = await Notification.requestPermission();
      this.permission = perm;
      if (perm !== 'granted') {
        this.loading = false;
        return { ok: false, message: 'Notification permission was blocked. Please allow it in browser site settings.' };
      }

      await this.syncSubscription();
      await firstValueFrom(this.api.sendTestPush());
      this.loading = false;
      return { ok: true, message: 'Notifications enabled! You will receive alerts for new messages & matches.' };
    } catch (e: any) {
      this.loading = false;
      return { ok: false, message: e?.message || 'Could not enable push notifications.' };
    }
  }

  async disableNotifications(): Promise<void> {
    if (!this.supported) return;
    this.loading = true;
    try {
      const reg = await navigator.serviceWorker.getRegistration('/sw.js');
      const existing = await reg?.pushManager.getSubscription();
      if (existing) {
        await firstValueFrom(this.api.unsubscribePush(existing.endpoint));
        await existing.unsubscribe();
      }
      this.subscribed = false;
    } catch {
      // Ignore cleanup errors
    } finally {
      this.loading = false;
    }
  }

  private async syncSubscription(): Promise<void> {
    const registration = await navigator.serviceWorker.register('/sw.js', { scope: '/' });
    await navigator.serviceWorker.ready;

    let sub = await registration.pushManager.getSubscription();
    if (!sub) {
      const keyRes = await firstValueFrom(this.api.getVapidPublicKey());
      const publicKey = keyRes?.publicKey;
      if (!publicKey) {
        throw new Error('Server push key unavailable');
      }
      sub = await registration.pushManager.subscribe({
        userVisibleOnly: true,
        applicationServerKey: this.urlBase64ToUint8Array(publicKey)
      });
    }

    const subJson = sub.toJSON();
    await firstValueFrom(this.api.subscribePush(subJson));
    this.subscribed = true;
  }

  private urlBase64ToUint8Array(base64String: string): Uint8Array {
    const padding = '='.repeat((4 - (base64String.length % 4)) % 4);
    const base64 = (base64String + padding).replace(/-/g, '+').replace(/_/g, '/');
    const rawData = window.atob(base64);
    const outputArray = new Uint8Array(rawData.length);
    for (let i = 0; i < rawData.length; ++i) {
      outputArray[i] = rawData.charCodeAt(i);
    }
    return outputArray;
  }
}
