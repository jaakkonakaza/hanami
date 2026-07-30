// Email clients need the theme's OKLCH colors converted to sRGB hex.
// Regenerate these values after changing the theme scales in hanami.css.
export const emailColors = {
	surface: {
		50: '#fefefe',
		100: '#f3fbf8',
		200: '#eff7f3',
		300: '#e4f4eb',
		400: '#daf2e4',
		500: '#d5ecdf',
		600: '#acc2b4',
		700: '#86948c',
		800: '#5c6961',
		900: '#363c39',
		950: '#101010'
	},
	primary: {
		50: '#fee6f0',
		100: '#fadae8',
		200: '#facbe0',
		300: '#fbbdd9',
		400: '#fbaed1',
		500: '#fc9fc9',
		600: '#e78db7',
		700: '#d27aa4',
		800: '#bd6892',
		900: '#a8557f',
		950: '#973f6d'
	}
} as const;
