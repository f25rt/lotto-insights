import React from 'react';
import ReactDOM from 'react-dom/client';
import { CssBaseline, ThemeProvider, createTheme } from '@mui/material';
import App from './App';
import './styles.css';
const theme=createTheme({palette:{mode:'light',primary:{main:'#4849eb'},background:{default:'#f5f6f8',paper:'#fff'},text:{primary:'#202536',secondary:'#8790a1'}},typography:{fontFamily:'Inter, ui-sans-serif, system-ui, -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif',button:{textTransform:'none',fontWeight:650}},shape:{borderRadius:14},components:{MuiButton:{styleOverrides:{root:{borderRadius:10,boxShadow:'none'}}},MuiCard:{styleOverrides:{root:{boxShadow:'0 2px 12px rgba(24,36,66,.035)',border:'1px solid #edf0f4'}}}}});
ReactDOM.createRoot(document.getElementById('root')!).render(<React.StrictMode><ThemeProvider theme={theme}><CssBaseline/><App/></ThemeProvider></React.StrictMode>);
