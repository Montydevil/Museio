export const config = {
  port: Number(process.env.PORT ?? 3000),
  appToken: process.env.APP_TOKEN ?? '',
  mbContact: process.env.MB_CONTACT ?? 'unknown@example.com',
  torboxKey: process.env.TORBOX_API_KEY ?? '',
  prowlarrUrl: (process.env.PROWLARR_URL ?? '').replace(/\/$/, ''),
  prowlarrKey: process.env.PROWLARR_API_KEY ?? '',
};
