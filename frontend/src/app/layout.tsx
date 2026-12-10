import type { Metadata } from 'next';
import { Italiana, Sora } from 'next/font/google';
import { ThemeProvider } from 'next-themes';
import './globals.css';
const italiana=Italiana({weight:'400',subsets:['latin'],variable:'--editorial'});
const sora=Sora({subsets:['latin'],variable:'--functional'});
export const metadata: Metadata={title:{default:'FinCore — Precision Finance',template:'%s | FinCore'},description:'Explore borrowing and plan your financial future.'};
export default function RootLayout({children}:{children:React.ReactNode}){return <html lang="en" suppressHydrationWarning><body className={`${italiana.variable} ${sora.variable}`}><ThemeProvider attribute="data-theme" defaultTheme="system" enableSystem>{children}</ThemeProvider></body></html>}
