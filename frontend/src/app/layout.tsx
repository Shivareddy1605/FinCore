import type { Metadata } from 'next';
import localFont from 'next/font/local';
import { ThemeProvider } from 'next-themes';
import './globals.css';
const italiana=localFont({src:'./fonts/italiana.woff2',weight:'400',variable:'--editorial'});
const sora=localFont({src:'./fonts/sora.woff2',weight:'100 800',variable:'--functional'});
export const metadata: Metadata={title:{default:'FinCore — Precision Finance',template:'%s | FinCore'},description:'Explore borrowing and plan your financial future.'};
export default function RootLayout({children}:{children:React.ReactNode}){return <html lang="en" suppressHydrationWarning><body className={`${italiana.variable} ${sora.variable}`}><ThemeProvider attribute="data-theme" defaultTheme="system" enableSystem>{children}</ThemeProvider></body></html>}
